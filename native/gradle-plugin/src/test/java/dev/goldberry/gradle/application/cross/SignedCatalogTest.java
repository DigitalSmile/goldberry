package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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
    void movingTagChecksOncePerDayAndHonorsOfflineAndForcedRefresh() throws Exception {
        var now = Clock.fixed(NOW, ZoneOffset.UTC);
        SignCatalogTest.qualifiedEvidence(candidate, root, HOST, HOST);
        var policy = SignCatalogTest.policy(root, 1, NOW, "qualified", List.of());
        Files.writeString(policy, Files.readString(policy).replace(NOW.plusSeconds(86400).toString(),
                NOW.plusSeconds(172800).toString()));
        var zip = root.resolve("stable.zip");
        SignCatalog.write(candidate, policy, root, zip, keys.getPrivate(), keys.getPublic(), NOW);
        var requests = new AtomicInteger();
        CatalogHistory.Source source = pending -> {
            requests.incrementAndGet();
            return publish(zip, pending);
        };
        var directory = root.resolve("history");
        try (var history = new CatalogHistory(directory, keys.getPublic())) {
            // A concurrent build must not replace the catalog until this history is closed.
            var busy = assertThrows(IOException.class, () -> new CatalogHistory(directory, keys.getPublic()).close());
            assertTrue(busy.getMessage().contains("Cannot lock"));
            assertThrows(IOException.class, () -> history.stable(now, true, false, source));
            var snapshot = history.stable(now, false, false, source);
            assertEquals(ArchiveFiles.sha256(zip), snapshot.pin());
            var cache = new ToolchainCache(root.resolve("empty"), true);
            assertEquals(1, history.pinned(cache, Ghcr.CATALOG, snapshot.pin(), now).revision());
        }
        try (var history = new CatalogHistory(directory, keys.getPublic())) {
            var day = Clock.fixed(NOW.plusSeconds(86400), ZoneOffset.UTC);
            history.stable(Clock.fixed(NOW.plusSeconds(86399), ZoneOffset.UTC), false, false, source);
            history.stable(day, true, true, source);
            assertEquals(1, requests.get());
            history.stable(day, false, false, source);
            assertEquals(2, requests.get());
            history.stable(day, false, true, source);
            assertEquals(3, requests.get());
        }
    }

    @Test
    void fallbackRequiresATransientFailureAndAStillValidStableSnapshot() throws Exception {
        var now = Clock.fixed(NOW, ZoneOffset.UTC);
        SignCatalogTest.qualifiedEvidence(candidate, root, HOST, HOST);
        var first = sign(1, NOW.minusSeconds(86000), List.of(control), List.of());
        var second = sign(2, NOW, List.of(control), List.of());
        CatalogHistory.Source unavailable = pending -> { throw new Ghcr.Unavailable("service down"); };
        try (var history = new CatalogHistory(root.resolve("history"), keys.getPublic())) {
            assertThrows(Ghcr.Unavailable.class, () -> history.stable(now, false, false, unavailable));
            history.stable(now, false, false, pending -> publish(first, pending));
            assertEquals(1, history.stable(now, false, true, unavailable).signed().revision());
            assertThrows(IOException.class, () -> history.stable(now, false, true,
                    pending -> { throw new IOException("invalid registry manifest"); }));
            assertThrows(IOException.class, () -> history.stable(now, false, true, pending -> publish(candidate, pending)));
            assertThrows(IOException.class, () -> history.stable(now, false, true, pending -> "0".repeat(64)));
            var expired = Clock.fixed(NOW.plusSeconds(400), ZoneOffset.UTC);
            assertThrows(IOException.class, () -> history.stable(expired, true, false, unavailable));
            assertThrows(Ghcr.Unavailable.class, () -> history.stable(expired, false, false, unavailable));
            assertEquals(2, history.stable(expired, false, false, pending -> publish(second, pending)).signed().revision());
        }
    }

    @Test
    void stableRejectsRollbackAndCannotMistakeALaterExplicitPinForPromotion() throws Exception {
        var now = Clock.fixed(NOW, ZoneOffset.UTC);
        SignCatalogTest.qualifiedEvidence(candidate, root, HOST, HOST);
        var first = sign(1, NOW, List.of(control), List.of());
        var recall = sign(2, NOW, List.of(), List.of(control));
        var partial = sign(3, NOW, List.of(arm), List.of(control));
        try (var history = new CatalogHistory(root.resolve("history"), keys.getPublic())) {
            history.stable(now, false, false, pending -> publish(first, pending));
            history.pinned(new ToolchainCache(root.resolve("cache"), true), recall.toUri(), ArchiveFiles.sha256(recall), now);
            assertThrows(IOException.class, () -> history.stable(now, true, false, pending -> publish(first, pending)));
            assertThrows(IOException.class, () -> history.stable(now, false, false, pending -> publish(first, pending)));
            var signed = history.stable(now, false, false, pending -> publish(recall, pending)).signed();
            var tool = signed.catalog().releases().get("25.6.5.1").get(HOST);
            assertThrows(IOException.class, () -> signed.requireLocal(HOST, tool));
            assertThrows(IOException.class, () -> history.stable(now, false, true, pending -> publish(partial, pending)));
            assertEquals(2, history.stable(now, true, false, pending -> publish(first, pending)).signed().revision());
        }
    }

    private static String publish(Path zip, Path pending) throws IOException {
        Files.copy(zip, pending, StandardCopyOption.REPLACE_EXISTING);
        return ArchiveFiles.sha256(zip);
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
        var missingPin = assertThrows(GradleException.class, task::check);
        assertTrue(missingPin.getMessage().contains("crossCatalogSha256 for a custom catalog source"));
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

    private SignedCatalog accept(Path zip, Instant now) throws IOException, InterruptedException {
        try (var history = new CatalogHistory(root.resolve("history"), keys.getPublic())) {
            return history.pinned(new ToolchainCache(root.resolve("downloads"), true),
                    zip.toUri(), ArchiveFiles.sha256(zip), Clock.fixed(now, ZoneOffset.UTC));
        }
    }
}
