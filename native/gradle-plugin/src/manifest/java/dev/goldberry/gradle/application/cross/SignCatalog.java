package dev.goldberry.gradle.application.cross;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Signs explicitly selected routes from a complete candidate in a separate, offline producer process.
final class SignCatalog {
    private static final Set<String> POLICY = Set.of("revision", "issuedAt", "expiresAt", "routes", "withdrawals");

    private SignCatalog() {}

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        var root = Path.of(args[0]);
        var output = root.resolve("signed").resolve(Catalog.NAME);
        var policy = path("GOLDBERRY_CATALOG_POLICY");
        var evidence = path("GOLDBERRY_CATALOG_EVIDENCE");
        var trusted = SignedCatalog.publicKey(path("GOLDBERRY_CATALOG_PUBLIC_KEY"));
        var key = new PKCS8EncodedKeySpec(Files.readAllBytes(path("GOLDBERRY_CATALOG_PRIVATE_KEY")));
        write(root.resolve(Catalog.NAME), policy, evidence, output,
                KeyFactory.getInstance("Ed25519").generatePrivate(key), trusted, Instant.now());
        System.out.print(ArchiveFiles.checksum(output));
    }

    private static Path path(String name) throws IOException {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IOException("Set " + name + " to the signing input path.");
        }
        return Path.of(value);
    }

    static void write(Path candidate, Path policy, Path evidenceDir, Path output,
            PrivateKey key, PublicKey trusted, Instant now) throws IOException, GeneralSecurityException {
        var catalog = Catalog.read(candidate);
        if (catalog.schema() != 2) {
            throw new IOException("Signing requires a schema 2 candidate.");
        }
        var settings = Toolchain.json(read(policy, Catalog.LIMIT));
        if (!settings.keySet().equals(POLICY) || !(settings.get("routes") instanceof List<?> routes)) {
            throw new IOException("Expected catalog policy fields " + POLICY + " and an array of routes.");
        }
        var files = new TreeMap<>(catalog.payload());
        int remaining = Catalog.LIMIT;
        for (var route : routes) {
            if (!(route instanceof String id)) {
                throw new IOException("Expected a route ID.");
            }
            SignedCatalog.checkId(id);
            var evidence = read(evidenceDir.resolve(id + ".json"), remaining);
            remaining -= evidence.length;
            if (files.put("verification/" + id + ".json", evidence) != null) {
                throw new IOException("Duplicate route " + id);
            }
        }
        var index = new TreeMap<String, Object>();
        POLICY.forEach(name -> index.put(name, settings.get(name)));
        index.put("schema", 3);
        index.put("status", "qualified");
        index.put("members", Manifests.hashes(files));
        var bytes = Manifests.json(index);
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(bytes);
        files.put("catalog.json", bytes);
        files.put("catalog.sig", signer.sign());
        Manifests.write(output, files, pending -> SignedCatalog.read(pending, trusted, now).checkPrevious(output, trusted));
    }

    private static byte[] read(Path path, int limit) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular signing input file " + path);
        }
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) {
                throw new IOException("Oversized catalog signing input " + path);
            }
            return bytes;
        }
    }
}
