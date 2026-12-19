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

/// Owns a private, architecture-specific Ubuntu image cache. A prepared disk depends on its
/// read-only Ubuntu backing file. Jobs receive only a temporary snapshot.
public enum LinuxImage {
    X64("linux-x64", "x86_64", "amd64", 403728896,
            "6276f470cea9c21de7398fddc0bc4fece670cded8b054792a797e5f80586fd2b"),
    ARM64("linux-arm64", "aarch64", "arm64", 388038656,
            "a5c9c84c6b89a67016c83631a0007570cf47c8ad19c35721ec33c0b8a699a867");

    private static final String RELEASE = "20261215";
    private static final String DISK = "disk.qcow2";
    private static final String KERNEL_SHA256 = "3bd668ebdb4c934c86eaddb023e44502dab97ea4ed3d038386009e34bd5cbef5";
    private final String target;
    private final String machine;
    private final String baseName;
    private final long size;
    private final String baseHash;

    LinuxImage(String target, String machine, String architecture, long size, String baseHash) {
        this.target = target;
        this.machine = machine;
        this.baseName = "ubuntu-26.04-minimal-cloudimg-" + architecture + ".img";
        this.size = size;
        this.baseHash = baseHash;
    }

    public String target() {
        return target;
    }

    /// Runs the isolated image tool and installer through the packaged launcher.
    @FunctionalInterface
    public interface Installer {
        void install(Path staging) throws IOException, InterruptedException;
    }

    /// Reuses verified local inputs without network access. Only a successful
    /// validation and clean shutdown may publish a directory under its key.
    public Path prepare(Path cache, Path payload, Installer installer) throws IOException, InterruptedException {
        try (var script = LinuxImage.class.getResourceAsStream("provision.sh")) {
            if (script == null) {
                throw new IOException("Use the Linux worker with its provisioning recipe");
            }
            // A bare user-data script makes cloud-init wait for a network on this offline VM.
            var userData = "#cloud-config\nusers: []\nssh_genkeytypes: [ed25519]\n"
                    + (this == ARM64 ? "growpart: {mode: 'off'}\nresize_rootfs: false\n" : "") + "runcmd:\n  - |\n"
                    + new String(script.readAllBytes(), UTF_8).replace("@MACHINE@", machine).indent(4);
            var root = Files.createDirectories(cache, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------"))).toAbsolutePath();
            checkCache(root);
            try (var channel = FileChannel.open(root.resolve(".lock"), CREATE, WRITE, NOFOLLOW_LINKS);
                    var _ = channel.lock()) {
                verifyKernel(root);
                ensureBase(root.resolve(baseName), Boolean.parseBoolean(System.getenv("GOLDBERRY_OFFLINE")));
                return provision(root, payload, userData, installer);
            }
        }
    }

    void ensureBase(Path base, boolean offline) throws IOException {
        if (!Files.exists(base, NOFOLLOW_LINKS)) {
            if (offline) {
                throw new IOException("Missing cached Ubuntu image in --offline mode: " + base);
            }
            download(base);
        }
        verifyBase(base);
    }

    Path provision(Path root, Path payload, String userData, Installer installer)
            throws IOException, InterruptedException {
        var toolHash = digest(payload);
        var identity = target + "-v1\n" + baseHash + "\n" + toolHash + "\n"
                + (this == ARM64 ? KERNEL_SHA256 + "\n" : "") + NoCloudSeed.NETWORK + userData;
        var key = HexFormat.of().formatHex(sha256().digest(identity.getBytes(UTF_8)));
        var ready = root.resolve(key);
        if (Files.exists(ready, NOFOLLOW_LINKS)) {
            checkDisk(ready);
            return ready;
        }
        var staging = Files.createTempDirectory(root, ".preparing-");
        System.err.println("Preparing " + target + ". See " + staging.resolve("console.log"));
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
    public Path verifiedDisk(Path directory) throws IOException {
        var ready = directory.toAbsolutePath().normalize();
        if (ready.getParent() == null) {
            throw new IOException("Expected a prepared image directory");
        }
        checkCache(ready.getParent());
        verifyKernel(ready.getParent());
        verifyBase(ready.getParent().resolve(baseName));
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

    private Path checkDisk(Path ready) throws IOException {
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

    private String manifest(String key, Path disk) throws IOException {
        return key + "  recipe\n" + baseHash + "  ../" + baseName + "\n"
                + (this == ARM64 ? KERNEL_SHA256 + "  ../Image\n" : "") + digest(disk) + "  " + DISK + "\n";
    }

    private void download(Path base) throws IOException {
        var uri = URI.create("https://cloud-images.ubuntu.com/minimal/releases/resolute/release-" + RELEASE + "/" + baseName);
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        var part = Files.createTempFile(base.getParent(), ".download-", ".img");
        part.toFile().deleteOnExit();
        try {
            try (var in = connection.getInputStream(); var out = Files.newOutputStream(part)) {
                if (connection.getResponseCode() != 200 || connection.getContentLengthLong() != size
                        || in.transferTo(out) != size) {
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

    private void verifyKernel(Path root) throws IOException {
        if (this == ARM64 && !KERNEL_SHA256.equals(digest(root.resolve("Image")))) {
            throw new IOException("Linux ARM64 kernel does not match the pinned SHA-256");
        }
    }

    private void verifyBase(Path base) throws IOException {
        if (Files.size(base) != size || !baseHash.equals(digest(base))) {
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
    public String[] createDisk() throws IOException {
        Files.createFile(Path.of(DISK));
        return new String[]{"qemu-img", "create", "-q", "-f", "qcow2", "-F", "qcow2", "-b", "../" + baseName, DISK, "16G"};
    }
}
