package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class SignedCatalogTest {
    private static final String HOST = "linux-x64";
    private static final String ARM = "linux-aarch64";
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @TempDir Path root;
    private KeyPair keys;
    private Path candidate;
    private String control;
    private String arm;

    @BeforeEach
    void setup() throws Exception {
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        candidate = ToolchainsTest.assemble(root);
        control = SignCatalogTest.evidence(candidate, root, HOST, HOST);
        arm = SignCatalogTest.evidence(candidate, root, HOST, ARM);
    }

    @Test
    void verifiesBothDirectionsIndependentlyAndChecksValidityOnOfflineReuse() throws Exception {
        var zip = sign(1, NOW, List.of(control, arm), List.of());
        var signed = accept(zip, NOW);
        var tools = signed.catalog().releases().get("25.6.5.1");
        signed.requireLocal(HOST, tools.get(HOST));
        signed.requireLocal(HOST, tools.get(ARM));
        assertThrows(IOException.class, () -> signed.requireLocal(ARM, tools.get(HOST)));
        assertThrows(IOException.class, () -> signed.requireLocal(HOST, tools.get("macos-aarch64")));
        assertThrows(IOException.class, () -> accept(zip, NOW.minusSeconds(1)));
        assertThrows(IOException.class, () -> accept(zip, NOW.plusSeconds(86400)));
        assertEquals(1, accept(zip, NOW.plusSeconds(1)).revision());
    }

    @Test
    void withdrawalPersistsAcrossRevisionsAndAnExpiredPredecessor() throws Exception {
        var original = sign(1, NOW, List.of(control, arm), List.of());
        accept(original, NOW);
        var recall = sign(2, NOW, List.of(), List.of(arm));
        var withdrawn = accept(recall, NOW);
        var target = withdrawn.catalog().releases().get("25.6.5.1").get(ARM);
        assertTrue(assertThrows(IOException.class, () -> withdrawn.requireLocal(HOST, target))
                .getMessage().contains("Withdrawn"));
        assertThrows(IOException.class, () -> accept(original, NOW));
        var later = NOW.plusSeconds(86400);
        var conflict = sign(2, later, List.of(control), List.of(arm));
        assertThrows(IOException.class, () -> accept(conflict, later));
        var forgotten = sign(3, later, List.of(arm), List.of());
        assertThrows(IOException.class, () -> accept(forgotten, later));
        var restored = sign(4, later, List.of(control), List.of(arm));
        assertEquals(4, accept(restored, later).revision());
        assertThrows(IOException.class, () -> sign(5, later, List.of(arm), List.of(arm)));
    }

    @Test
    void corruptOrInterruptedUpdatePreservesTheLastAcceptedCatalog() throws Exception {
        var good = sign(1, NOW, List.of(control), List.of());
        accept(good, NOW);
        var next = sign(2, NOW, List.of(arm), List.of());
        for (var entry : List.of("catalog.json", "catalog.sig", "verification/" + arm + ".json",
                "manifests/" + HOST + "/graal-25.6.5.1.json")) {
            var files = Catalog.unpack(next);
            files.get(entry)[0] ^= 1;
            var bad = Manifests.write(root.resolve("bad.zip"), files, ignored -> {});
            assertThrows(IOException.class, () -> accept(bad, NOW));
            assertEquals(1, accept(good, NOW).revision());
        }
        Files.write(next, new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> accept(next, NOW));
        assertEquals(1, accept(good, NOW).revision());
        assertThrows(IOException.class, () -> accept(candidate, NOW));
    }

    @Test
    void signingRequiresPassingEvidenceBoundToBothManifestsAndAdapter() throws Exception {
        var report = root.resolve(arm + ".json");
        var original = Files.readString(report);
        for (var text : List.of("passed", "native-image-v1", "hostManifestSha256", "targetManifestSha256",
                "sourceRevision", "executableSha256", "tests", "targetOs")) {
            Files.writeString(report, original.replace(text, "unknown"));
            assertThrows(IOException.class, () -> sign(1, NOW, List.of(arm), List.of()), text);
        }
        Files.writeString(report, original.replace("local", "split"));
        var split = accept(sign(1, NOW, List.of(arm), List.of()), NOW);
        var tool = split.catalog().releases().get("25.6.5.1").get(ARM);
        assertThrows(IOException.class, () -> split.requireLocal(HOST, tool));
    }

    @Test
    void prepareNeverFallsBackToCandidateWhenATrustedKeyWasSupplied() throws Exception {
        var key = Files.write(root.resolve("key.der"), keys.getPublic().getEncoded());
        assertEquals(keys.getPublic(), SignedCatalog.publicKey(key));
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        var task = project.getTasks().register("prepare", CrossInputs.class).get();
        task.getPrepare().set(true);
        task.getOffline().set(true);
        task.getHost().set(HOST);
        task.getHome().fileValue(root.resolve("missing").toFile());
        task.getCache().fileValue(root.resolve("cache").toFile());
        task.getCatalogHistory().fileValue(root.resolve("accepted").toFile());
        task.getTargets().set(List.of(HOST));
        task.getCatalogKey().set(key.toString());
        task.getCatalog().set(candidate.toUri().toString());
        task.getCatalogSha256().set(ArchiveFiles.sha256(candidate));
        var failure = assertThrows(GradleException.class, task::check);
        assertTrue(failure.getMessage().contains("Missing catalog.sig"), failure.getMessage());
    }

    private Path sign(int revision, Instant now, List<String> routes, List<String> withdrawals) throws Exception {
        var policy = SignCatalogTest.policy(root, revision, now, routes, withdrawals);
        var zip = Files.createTempDirectory(root, "signed-").resolve(Catalog.NAME);
        SignCatalog.write(candidate, policy, root, zip, keys.getPrivate(), keys.getPublic(), now);
        return zip;
    }

    private SignedCatalog accept(Path zip, Instant now) throws IOException {
        return SignedCatalog.accept(zip, ArchiveFiles.sha256(zip), keys.getPublic(), root.resolve("history"), now);
    }
}
