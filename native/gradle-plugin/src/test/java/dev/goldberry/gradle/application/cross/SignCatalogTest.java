package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignCatalogTest {
    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final String HOST = "linux-x64";

    @TempDir Path root;

    @Test
    void signsSelectedRoutesReproduciblyWithoutModifyingTheCandidate() throws Exception {
        var candidate = ToolchainsTest.assemble(root);
        var original = Files.readAllBytes(candidate);
        var control = evidence(candidate, root, HOST, HOST);
        var arm = evidence(candidate, root, HOST, "linux-aarch64");
        var policy = policy(root, 1, NOW, List.of(control, arm), List.of());
        var output = root.resolve("signed").resolve(Catalog.NAME);
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        SignCatalog.write(candidate, policy, root, output, keys.getPrivate(), keys.getPublic(), NOW);
        var saved = Files.readAllBytes(output);
        try (var zip = new ZipFile(output.toFile())) {
            assertEquals(1, zip.stream().filter(entry -> entry.getName().startsWith("abi/")).count());
            assertEquals(2, zip.stream().filter(entry -> entry.getName().startsWith("verification/")).count());
        }
        SignCatalog.write(candidate, policy, root, output, keys.getPrivate(), keys.getPublic(), NOW.plusSeconds(1));
        assertArrayEquals(saved, Files.readAllBytes(output));
        assertArrayEquals(original, Files.readAllBytes(candidate));
        assertThrows(IOException.class, () -> Catalog.read(output));
    }

    @Test
    void aNewPolicyMustRespectThePreviouslySignedOutputEvenAfterExpiry() throws Exception {
        var candidate = ToolchainsTest.assemble(root);
        var control = evidence(candidate, root, HOST, HOST);
        var arm = evidence(candidate, root, HOST, "linux-aarch64");
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var output = root.resolve("signed.zip");
        var policy = policy(root, 2, NOW, List.of(control), List.of(arm));
        SignCatalog.write(candidate, policy, root, output, keys.getPrivate(), keys.getPublic(), NOW);
        var saved = Files.readAllBytes(output);
        var later = NOW.plus(2, ChronoUnit.DAYS);
        for (var revision : List.of(1, 2, 3)) {
            policy(root, revision, later, List.of(control), revision == 3 ? List.of() : List.of(arm));
            assertThrows(IOException.class, () -> SignCatalog.write(candidate, policy, root, output,
                    keys.getPrivate(), keys.getPublic(), later));
            assertArrayEquals(saved, Files.readAllBytes(output));
        }
        policy(root, 3, later, List.of(control), List.of(arm));
        SignCatalog.write(candidate, policy, root, output, keys.getPrivate(), keys.getPublic(), later);
        assertEquals(3, SignedCatalog.read(output, keys.getPublic(), later).revision());
    }

    @Test
    void rejectsBadInputsAndFailedSelfVerificationBeforeReplacingThePreviousOutput() throws Exception {
        var candidate = ToolchainsTest.assemble(root);
        var route = evidence(candidate, root, HOST, HOST);
        var policy = policy(root, 1, NOW, List.of(route), List.of());
        var output = root.resolve("signed.zip");
        var generator = KeyPairGenerator.getInstance("Ed25519");
        var keys = generator.generateKeyPair();
        SignCatalog.write(candidate, policy, root, output, keys.getPrivate(), keys.getPublic(), NOW);
        var previous = Files.readAllBytes(output);
        assertThrows(IOException.class, () -> SignCatalog.write(candidate, policy, root, output,
                keys.getPrivate(), generator.generateKeyPair().getPublic(), NOW));
        for (var routes : List.of(List.of(route, route), List.of("../private"),
                List.of("linux-x64--windows-x64--graal-25.6.5.1"))) {
            policy(root, 2, NOW, routes, List.of());
            assertThrows(IOException.class, () -> SignCatalog.write(candidate, policy, root, output,
                    keys.getPrivate(), keys.getPublic(), NOW));
        }
        Files.writeString(policy, "{\"routes\":[],\"status\":\"qualified\"}");
        assertThrows(IOException.class, () -> SignCatalog.write(candidate, policy, root, output,
                keys.getPrivate(), keys.getPublic(), NOW));
        assertArrayEquals(previous, Files.readAllBytes(output));
        try (var files = Files.list(root)) {
            assertEquals(0, files.filter(path -> path.toString().endsWith(".tmp")).count());
        }
    }

    static Path policy(Path dir, int revision, Instant now, List<String> routes, List<String> withdrawals)
            throws IOException {
        return Files.write(Files.createDirectories(dir).resolve("policy.json"), Manifests.json(Map.of(
                "revision", revision, "issuedAt", now.toString(), "expiresAt", now.plus(1, ChronoUnit.DAYS).toString(),
                "routes", routes, "withdrawals", withdrawals)));
    }

    static String evidence(Path candidate, Path directory, String host, String target) throws IOException {
        var catalog = Catalog.read(candidate);
        var tools = catalog.releases().get("25.6.5.1");
        var tag = tools.get(target).tag();
        var id = host + "--" + target + "--" + tag;
        Files.write(Files.createDirectories(directory).resolve(id + ".json"), Manifests.json(Map.ofEntries(
                Map.entry("host", host), Map.entry("target", target), Map.entry("tag", tag),
                Map.entry("hostManifestSha256", Catalog.digest(catalog.manifest(tools.get(host)))),
                Map.entry("targetManifestSha256", Catalog.digest(catalog.manifest(tools.get(target)))),
                Map.entry("adapter", "native-image-v1"), Map.entry("link", "local"),
                Map.entry("hostOs", "fixture host"), Map.entry("targetOs", "fixture target"),
                Map.entry("sourceRevision", "d".repeat(40)), Map.entry("executableSha256", "b".repeat(64)),
                Map.entry("tests", List.of("native-control", "counter")), Map.entry("result", "passed"))));
        return id;
    }
}
