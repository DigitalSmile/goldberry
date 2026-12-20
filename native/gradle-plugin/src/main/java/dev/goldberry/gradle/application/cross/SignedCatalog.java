package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// A signed decision about individual host, target and CE combinations.
record SignedCatalog(Catalog catalog, int revision, String indexDigest, Instant issuedAt, Instant expiresAt,
                     Map<String, String> links, Set<String> withdrawals) {
    static final String ADAPTER = "native-image-v1";
    private static final Set<String> PLATFORMS = Arrays.stream(HostTarget.values())
            .map(HostTarget::classifier).collect(Collectors.toUnmodifiableSet());

    static PublicKey publicKey(Path path) throws IOException {
        try {
            var spec = new X509EncodedKeySpec(Files.readAllBytes(path));
            return KeyFactory.getInstance("Ed25519").generatePublic(spec);
        } catch (GeneralSecurityException invalid) {
            throw new IOException("Expected an Ed25519 public key in X.509 DER format", invalid);
        }
    }

    static SignedCatalog read(Path zip, PublicKey trusted, Instant now) throws IOException {
        var signed = authenticate(zip, trusted);
        if (now.isBefore(signed.issuedAt) || !now.isBefore(signed.expiresAt)) {
            throw new IOException("Signed catalog is not yet valid or has expired");
        }
        return signed;
    }

    /// Preserve the last signed decision outside the evictable download cache, even on a route miss.
    static SignedCatalog accept(Path zip, String pin, PublicKey trusted, Path history, Instant now) throws IOException {
        var directory = Files.createDirectories(history.resolve(Catalog.digest(trusted.getEncoded())));
        var current = directory.resolve(Catalog.NAME);
        try (var channel = FileChannel.open(directory.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            if (!lock.isValid()) throw new IOException("Cannot lock catalog history");
            var first = Files.notExists(current);
            if (!first && ArchiveFiles.sha256(current).equals(pin)) return read(current, trusted, now);
            var pending = Files.createTempFile(directory, "catalog-", ".part");
            try {
                Files.copy(zip, pending, StandardCopyOption.REPLACE_EXISTING);
                if (!ArchiveFiles.sha256(pending).equals(pin)) throw new IOException("Signed catalog SHA-256 mismatch");
                var next = read(pending, trusted, now);
                next.checkPrevious(current, trusted);
                Files.move(pending, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return next;
            } finally {
                Files.deleteIfExists(pending);
            }
        } catch (OverlappingFileLockException busy) {
            throw new IOException("Another build in this JVM is updating the signed catalog. Retry the build.", busy);
        }
    }

    // An expired snapshot still sets the minimum revision and preserves past withdrawals.
    private static SignedCatalog authenticate(Path zip, PublicKey trusted) throws IOException {
        var files = Catalog.unpack(zip);
        var bytes = Catalog.require(files, "catalog.json");
        var signature = Catalog.require(files, "catalog.sig");
        try {
            var verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(trusted);
            verifier.update(bytes);
            if (!verifier.verify(signature)) throw new IOException("Invalid catalog signature");
        } catch (GeneralSecurityException invalid) {
            throw new IOException("Cannot verify catalog signature", invalid);
        }
        files.remove("catalog.json");
        files.remove("catalog.sig");
        var index = Toolchain.json(bytes);
        if (!Integer.valueOf(3).equals(index.get("schema")) || !"qualified".equals(index.get("status"))
                || !(index.get("revision") instanceof Integer revision) || revision < 1) {
            throw new IOException("Expected a signed schema 3 catalog with a positive revision");
        }
        var issued = timestamp(index, "issuedAt");
        var expires = timestamp(index, "expiresAt");
        if (!issued.isBefore(expires)) throw new IOException("Invalid catalog validity interval");
        Catalog.verifyMembers(index, files);
        var routes = ids(index, "routes");
        var withdrawn = ids(index, "withdrawals");
        if (routes.isEmpty() && withdrawn.isEmpty() || !Collections.disjoint(routes, withdrawn)) {
            throw new IOException("Expected a catalog decision with no withdrawn route active");
        }
        var links = new HashMap<String, String>();
        for (var id : routes) {
            var name = "verification/" + id + ".json";
            var evidence = Toolchain.json(Catalog.require(files, name));
            files.remove(name);
            links.put(id, verify(id, evidence, files));
        }
        return new SignedCatalog(Catalog.measurements(3, files), revision, Catalog.digest(bytes), issued, expires,
                Map.copyOf(links), Set.copyOf(withdrawn));
    }

    private static Instant timestamp(Map<?, ?> index, String name) throws IOException {
        try {
            return Instant.parse(Toolchain.field(index, name));
        } catch (DateTimeParseException invalid) {
            throw new IOException("Invalid catalog " + name, invalid);
        }
    }

    private static Set<String> ids(Map<?, ?> index, String name) throws IOException {
        if (!(index.get(name) instanceof List<?> values)) throw new IOException("Missing catalog " + name);
        var ids = new HashSet<String>();
        for (var value : values) {
            if (!(value instanceof String id) || !ids.add(id)) {
                throw new IOException("Invalid or duplicate entry in " + name);
            }
            checkId(id);
        }
        return ids;
    }

    static void checkId(String id) throws IOException {
        var fields = id.split("--", -1);
        if (id.length() > 128 || fields.length != 3 || !PLATFORMS.contains(fields[0]) || !PLATFORMS.contains(fields[1])
                || !fields[2].matches("(jdk|graal)-[0-9]{2,4}(\\.[0-9]+)*")
                || !Toolchain.version(fields[2].substring(fields[2].indexOf('-') + 1))) {
            throw new IOException("Expected a host--target--release route ID");
        }
    }

    private static String verify(String id, Map<?, ?> data, Map<String, byte[]> files) throws IOException {
        var host = Toolchain.field(data, "host");
        var target = Toolchain.field(data, "target");
        var tag = Toolchain.field(data, "tag");
        var link = Toolchain.field(data, "link");
        Toolchain.field(data, "hostOs");
        Toolchain.field(data, "targetOs");
        Toolchain.pin(Toolchain.field(data, "executableSha256"));
        if (!id.equals(host + "--" + target + "--" + tag)
                || !ADAPTER.equals(data.get("adapter")) || !Set.of("local", "split").contains(link)
                || !Toolchain.field(data, "sourceRevision").matches("[0-9a-f]{40}|[0-9a-f]{64}")
                || !"passed".equals(data.get("result")) || !(data.get("tests") instanceof List<?> tests)
                || tests.isEmpty() || tests.stream().anyMatch(item -> !(item instanceof String test) || test.isBlank())
                || !Catalog.digest(Catalog.require(files, Catalog.manifest(host, tag))).equals(data.get("hostManifestSha256"))
                || !Catalog.digest(Catalog.require(files, Catalog.manifest(target, tag))).equals(data.get("targetManifestSha256"))) {
            throw new IOException("Invalid or mismatched qualification evidence for " + id);
        }
        return link;
    }

    void requireLocal(String host, Toolchain target) throws IOException {
        var id = host + "--" + target.target() + "--" + target.tag();
        if (withdrawals.contains(id)) throw new IOException("Withdrawn toolchain " + id);
        if (!"local".equals(links.get(id))) throw new IOException("No qualified local build for " + id);
    }

    void checkPrevious(Path current, PublicKey trusted) throws IOException {
        if (Files.notExists(current)) return;
        var previous = authenticate(current, trusted);
        if (revision < previous.revision || (revision == previous.revision && !indexDigest.equals(previous.indexDigest))) {
            throw new IOException("Refusing catalog rollback or conflicting revision " + revision);
        }
        if (!withdrawals.containsAll(previous.withdrawals)) {
            throw new IOException("A signed catalog cannot discard a previous withdrawal");
        }
    }
}
