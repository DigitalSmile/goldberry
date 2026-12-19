package dev.goldberry.guest.probe.linux;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import javax.net.ssl.HttpsURLConnection;

/// Owns the private Linux x64 image cache. A prepared disk depends on its
/// read-only Ubuntu backing file. Jobs receive only a temporary snapshot.
public final class LinuxImage {
    private static final String RELEASE = "20261215";
    private static final String BASE = "ubuntu-26.04-minimal-cloudimg-amd64.img";
    private static final String SHA256 = "6276f470cea9c21de7398fddc0bc4fece670cded8b054792a797e5f80586fd2b";
    private static final long SIZE = 403728896;
    private static final String DISK = "disk.qcow2";

    private LinuxImage() {}

    /// Runs the isolated image tool and installer through the packaged launcher.
    @FunctionalInterface
    public interface Installer {
        void install(Path staging) throws IOException, InterruptedException;
    }

    /// Reuses verified local inputs without network access. Only a successful
    /// validation and clean shutdown may publish a directory under its key.
    public static Path prepare(Path cache, Path payload, Installer installer) throws IOException, InterruptedException {
        try (var script = LinuxImage.class.getResourceAsStream("provision.sh")) {
            if (script == null) {
                throw new IOException("Use the Linux x64 worker with its provisioning recipe");
            }
            // A bare user-data script makes cloud-init wait for a network on this offline VM.
            var userData = "#cloud-config\nusers: []\nssh_genkeytypes: [ed25519]\nruncmd:\n  - |\n"
                    + new String(script.readAllBytes(), UTF_8).indent(4);
            var root = Files.createDirectories(cache, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------"))).toAbsolutePath();
            checkCache(root);
            try (var channel = FileChannel.open(root.resolve(".lock"), CREATE, WRITE, NOFOLLOW_LINKS);
                    var _ = channel.lock()) {
                ensureBase(root.resolve(BASE), Boolean.parseBoolean(System.getenv("GOLDBERRY_OFFLINE")));
                return provision(root, payload, userData, installer);
            }
        }
    }

    static void ensureBase(Path base, boolean offline) throws IOException {
        if (!Files.exists(base, NOFOLLOW_LINKS)) {
            if (offline) {
                throw new IOException("Missing cached Ubuntu image in --offline mode: " + base);
            }
            download(base);
        }
        verifyBase(base);
    }

    static Path provision(Path root, Path payload, String userData, Installer installer)
            throws IOException, InterruptedException {
        var toolHash = digest(payload);
        var identity = "linux-x64-v1\n" + SHA256 + "\n" + toolHash + "\n" + NoCloudSeed.NETWORK + userData;
        var key = HexFormat.of().formatHex(sha256().digest(identity.getBytes(UTF_8)));
        var ready = root.resolve(key);
        if (Files.exists(ready, NOFOLLOW_LINKS)) {
            checkDisk(ready);
            return ready;
        }
        var staging = Files.createTempDirectory(root, ".preparing-");
        System.err.println("Preparing Linux x64. See " + staging.resolve("console.log"));
        var disk = staging.resolve(DISK);
        var tools = staging.resolve("tools.tar");
        var seed = staging.resolve("seed.iso");
        // The one-shot launcher can receive SIGINT while the guest is booting.
        disk.toFile().deleteOnExit();
        tools.toFile().deleteOnExit();
        seed.toFile().deleteOnExit();
        Files.writeString(staging.resolve("recipe"), identity);
        try {
            Files.copy(payload, tools, NOFOLLOW_LINKS);
            if (!toolHash.equals(digest(tools))) {
                throw new IOException("Toolchain changed during staging");
            }
            NoCloudSeed.write(seed, "goldberry-" + key, userData);
            installer.install(staging);
            Files.delete(tools);
            Files.delete(seed);
            Files.setPosixFilePermissions(disk, PosixFilePermissions.fromString("r--------"));
            Files.writeString(staging.resolve("SHA256SUMS"), manifest(key, disk));
            return Files.move(staging, ready, ATOMIC_MOVE);
        } finally {
            // Only a failed install still has a staging directory.
            if (Files.isDirectory(staging, NOFOLLOW_LINKS)) {
                Files.deleteIfExists(tools);
                Files.deleteIfExists(seed);
                Files.deleteIfExists(disk);
            }
        }
    }

    /// Validate both files of the backing chain before booting a disposable job.
    public static Path verifiedDisk(Path directory) throws IOException {
        var ready = directory.toAbsolutePath().normalize();
        if (ready.getParent() == null) {
            throw new IOException("Expected a prepared image directory");
        }
        checkCache(ready.getParent());
        verifyBase(ready.getParent().resolve(BASE));
        return checkDisk(ready);
    }

    private static void checkCache(Path root) throws IOException {
        var owner = root.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        if (!Files.isDirectory(root, NOFOLLOW_LINKS) || !Files.getOwner(root).equals(owner)
                || ((int) Files.getAttribute(root, "unix:mode") & 0022) != 0) {
            throw new IOException("Expected an owned cache without group or other write access: " + root);
        }
    }

    private static Path checkDisk(Path ready) throws IOException {
        var disk = ready.resolve(DISK);
        var sums = ready.resolve("SHA256SUMS");
        var key = ready.getFileName().toString();
        if (!key.matches("[0-9a-f]{64}") || !Files.isDirectory(ready, NOFOLLOW_LINKS)
                || !Files.isRegularFile(sums, NOFOLLOW_LINKS)
                || !key.equals(digest(ready.resolve("recipe")))
                || !Files.readString(sums).equals(manifest(key, disk))) {
            throw new IOException("Damaged Linux image cache entry: " + ready);
        }
        return disk;
    }

    private static String manifest(String key, Path disk) throws IOException {
        return key + "  recipe\n" + SHA256 + "  ../" + BASE + "\n" + digest(disk) + "  " + DISK + "\n";
    }

    private static void download(Path base) throws IOException {
        var uri = URI.create("https://cloud-images.ubuntu.com/minimal/releases/resolute/release-" + RELEASE + "/" + BASE);
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        var part = Files.createTempFile(base.getParent(), ".download-", ".img");
        part.toFile().deleteOnExit();
        try {
            try (var in = connection.getInputStream(); var out = Files.newOutputStream(part)) {
                if (connection.getResponseCode() != 200 || connection.getContentLengthLong() != SIZE
                        || in.transferTo(out) != SIZE) {
                    throw new IOException("Unexpected Ubuntu download from " + uri);
                }
            }
            verifyBase(part);
            Files.setPosixFilePermissions(part, PosixFilePermissions.fromString("r--------"));
            Files.move(part, base, ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part);
            connection.disconnect();
        }
    }

    private static void verifyBase(Path base) throws IOException {
        if (Files.size(base) != SIZE || !SHA256.equals(digest(base))) {
            throw new IOException("Ubuntu image does not match the pinned SHA-256: " + base);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String digest(Path file) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) == 0) {
            throw new IOException("Expected a nonempty regular file: " + file);
        }
        try (var input = new DigestInputStream(Files.newInputStream(file), sha256())) {
            input.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(input.getMessageDigest().digest());
        }
    }

    /// Fixed relative backing name keeps the cache relocatable as a unit.
    public static String[] createDisk() throws IOException {
        Files.createFile(Path.of(DISK));
        return new String[]{"qemu-img", "create", "-q", "-f", "qcow2", "-F", "qcow2", "-b", "../" + BASE, DISK, "16G"};
    }
}
