package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

class QualifyCatalogTest {
    private static final String HOST = "windows-x64";
    private static final String TARGET = "linux-x64";
    private static final String TAG = "graal-25.6.5.1";
    private static final String ROUTE = HOST + "--" + TARGET + "--" + TAG;
    private static final String REVISION = "d".repeat(40);

    @TempDir Path root;
    private Path candidate;
    private Path output;
    private Path review;
    private Path counter;
    private Path showcase;
    private String pin;

    @BeforeEach
    void inputs() throws IOException {
        candidate = ToolchainsTest.assemble(root);
        pin = ArchiveFiles.sha256(candidate);
        output = root.resolve("approved");
        review = Files.createDirectory(root.resolve("supplemental")).resolve(ROUTE + ".json");
        counter = smoke("counter", "offscreen", "Goldberry E2E passed: " + TARGET, "a");
        showcase = smoke("showcase", "gpu", "Goldberry Showcase passed: " + TARGET + " gpu", "b");
        supplement();
    }

    private Path smoke(String app, String presentation, String marker, String digest) throws IOException {
        var path = Files.createDirectory(root.resolve(app)).resolve(HOST + "-to-" + TARGET + ".json");
        var catalog = Catalog.read(candidate);
        var tool = catalog.releases().get("25.6.5.1").get(TARGET);
        var build = Map.ofEntries(Map.entry("host", HOST), Map.entry("target", TARGET), Map.entry("release", TAG),
                Map.entry("catalogSha256", pin), Map.entry("manifestSha256", Catalog.digest(catalog.manifest(tool))),
                Map.entry("abiSha256", tool.abiSha256()), Map.entry("status", "linked"), Map.entry("link", "local"),
                Map.entry("adapter", "native-image-v1"), Map.entry("executable", app),
                Map.entry("executableSha256", digest.repeat(64)));
        return Files.write(path, Manifests.json(Map.ofEntries(Map.entry("application", app),
                Map.entry("presentation", presentation), Map.entry("host", HOST), Map.entry("target", TARGET),
                Map.entry("hostOs", "Windows-2022"), Map.entry("targetOs", "Linux-6.8"),
                Map.entry("sourceRevision", REVISION), Map.entry("build", build), Map.entry("result", "passed"),
                Map.entry("controlSha256", "c".repeat(64)), Map.entry("inputsSha256", "f".repeat(64)),
                Map.entry("output", marker + "\r\n"), Map.entry("controlOutput", marker + "\n"))));
    }

    private void supplement() throws IOException {
        Files.write(review, Manifests.json(Map.ofEntries(Map.entry("host", HOST), Map.entry("target", TARGET),
                Map.entry("tag", TAG), Map.entry("catalogSha256", pin), Map.entry("sourceRevision", REVISION),
                Map.entry("minimumOs", "Linux-5.15"), Map.entry("currentOs", "Linux-6.8"),
                Map.entry("counterReportSha256", ArchiveFiles.sha256(counter)),
                Map.entry("showcaseReportSha256", ArchiveFiles.sha256(showcase)),
                Map.entry("tests", Qualification.TESTS), Map.entry("result", "passed"))));
    }

    @Test
    void exactComparisonsAndReviewedCoverageCanBeSignedOffline() throws Exception {
        qualify();
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var now = Instant.parse("2026-12-22T12:00:00Z");
        var policy = SignCatalogTest.policy(root, 1, now, "qualified", List.of());
        var signed = root.resolve("signed.zip");
        SignCatalog.write(candidate, policy, output, signed, keys.getPrivate(), keys.getPublic(), now);
        var result = SignedCatalog.read(signed, keys.getPublic(), now);
        Qualification.require(result);
        assertEquals(Map.of(ROUTE, "local"), result.links());
        var report = Toolchain.json(result.evidence().get(ROUTE));
        assertEquals(ArchiveFiles.sha256(review), report.get("supplementalReportSha256"));
        assertEquals("b".repeat(64), report.get("showcaseSha256"));
        assertEquals("a".repeat(64), report.get("executableSha256"));
        assertThrows(IOException.class, this::qualify);
    }

    @Test
    void rejectsAStaleDigestOrRouteEvenIfTheReviewedFilesAreRehashed() throws IOException {
        var original = Files.readString(showcase);
        Files.writeString(showcase, original + "\n");
        assertThrows(IOException.class, this::qualify);
        for (var invalid : List.of(original.replace(REVISION, "e".repeat(40)),
                original.replace("Showcase passed", "Showcase failed"), original.replace("Linux-6.8", "macOS-15"),
                original.replace(pin, "0".repeat(64)), original.replace("native-image-v1", "unknown"),
                original.replace("manifestSha256", "missingManifest"), original.replace("controlOutput", "noControl"),
                original.replace("windows-x64", "linux-aarch64"), original.replace("gpu", "offscreen"))) {
            Files.writeString(showcase, invalid);
            supplement();
            assertThrows(IOException.class, this::qualify);
            assertFalse(Files.exists(output));
        }
    }

    @Test
    void noIncompleteOrPartialBatchCanReachTheSigner() throws IOException {
        var original = Files.readString(review);
        for (var invalid : List.of(original.replace("minimal-main", "counter"),
                original.replace("visible-click", "offscreen"), original.replace("Linux-5.15", "Linux-6.8"),
                original.replace("minimumOs", "missing"), original.replace("passed", "skipped"))) {
            Files.writeString(review, invalid);
            assertThrows(IOException.class, this::qualify);
        }
        Files.delete(review);
        assertThrows(IOException.class, this::qualify);
        supplement();
        Files.writeString(review.resolveSibling("linux-x64--macos-aarch64--" + TAG + ".json"), original);
        assertThrows(IOException.class, this::qualify);
        assertFalse(Files.exists(output));
    }

    private void qualify() throws IOException {
        QualifyCatalog.write(candidate, pin, REVISION, root, output);
    }
}
