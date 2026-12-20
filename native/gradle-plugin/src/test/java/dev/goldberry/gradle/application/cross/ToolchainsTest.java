package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import groovy.json.JsonOutput;
import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.GoldberryApplicationPlugin;
import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;

class ToolchainsTest {
    private static final String SOURCE = ".:git:123+ compiler:456 substratevm:789";
    private static final byte[] ABI = {1, 2, 3};
    private static final String PIN = "a".repeat(64);

    @TempDir Path root;

    @Test
    void aRunnerOrCeUpdateInvalidatesItsMeasurement() throws Exception {
        var key = Fingerprint.key("os", "1", ABI);
        assertEquals(key, Fingerprint.key("os", "1", ABI.clone()));
        assertNotEquals(key, Fingerprint.key("os", "2", ABI));
        assertNotEquals(key, Fingerprint.key("next", "1", ABI));
        assertNotEquals(key, Fingerprint.key("os", "1", new byte[]{0}));
    }

    @Test
    void onlyReleasedCeArchivesWithUpstreamSha256AreCandidates() throws Exception {
        var release = """
                {"tag_name":"graal-25.6.5.1","draft":false,"prerelease":false,
                 "assets":[{"name":"graalvm-community-jdk-25i6-25.0.5.1_windows-x64_bin.zip","digest":"sha256:%s"}]}
                """.formatted(PIN);
        assertEquals("sha256:" + PIN, Manifests.archive("windows-x64", "25.6.5.1",
                release.getBytes(StandardCharsets.UTF_8)).get("digest"));
        for (var invalid : List.of(release.replace(PIN, ""), release.replace("false", "true"),
                release.replace("windows", "linux"), release.replace("graal-25", "graal-26"))) {
            assertThrows(IOException.class, () -> Manifests.archive("windows-x64", "25.6.5.1",
                    invalid.getBytes(StandardCharsets.UTF_8)));
        }
    }

    static Path assemble(Path root) throws IOException {
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var dir = Files.createDirectory(root.resolve(target));
            Files.writeString(dir.resolve("manifest.json"), manifest(target));
            Files.write(dir.resolve("abi.zip"), ABI);
        }
        return Manifests.assemble(root);
    }

    @Test
    void catalogRoundTripDeduplicatesMeasurementsAndRejectsStaleInputs() throws Exception {
        var zip = assemble(root);
        var saved = Files.readAllBytes(zip);
        assertArrayEquals(saved, Files.readAllBytes(Manifests.assemble(root)));
        var catalog = Catalog.read(zip);
        assertEquals(4, catalog.tools().size());
        assertEquals(5, catalog.payload().size());
        var windows = catalog.tools().get("windows-x64");
        var host = new Properties();
        host.setProperty("JAVA_VERSION", "25.0.5.1");
        host.setProperty("GRAALVM_VERSION", "25.6.5.1");
        host.setProperty("SOURCE", SOURCE);
        windows.match(host);
        host.setProperty("SOURCE", SOURCE.replace("456", "123"));
        assertThrows(IOException.class, () -> windows.match(host));
        Files.write(root.resolve("windows-x64/abi.zip"), new byte[]{4});
        assertThrows(IOException.class, () -> Manifests.assemble(root));
        assertArrayEquals(saved, Files.readAllBytes(zip));
    }

    @Test
    void defaultRegistryNeedsOnlyTheTrustedPinAndReusesTheOfflineCache() throws Exception {
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        project.getPlugins().apply("application");
        project.getPlugins().apply(GoldberryApplicationPlugin.class);
        var task = project.getTasks().named("goldberryCrossPrepare", CrossInputs.class).get();
        var url = URI.create(task.getCatalog().get());
        assertEquals(URI.create("oci://ghcr.io/digitalsmile/goldberry-toolchains"), url);
        var source = assemble(root);
        var pin = ArchiveFiles.sha256(source);
        var cache = new ToolchainCache(root.resolve("cache"), true);
        assertThrows(IOException.class, () -> cache.fetch(url, Catalog.NAME, pin, Catalog.LIMIT));
        var cached = cache.fetch(source.toUri(), Catalog.NAME, pin, Catalog.LIMIT);
        assertEquals(cached, cache.fetch(url, Catalog.NAME, pin, Catalog.LIMIT));
        Files.writeString(cached, "broken");
        assertThrows(IOException.class, () -> cache.fetch(url, Catalog.NAME, pin, Catalog.LIMIT));
    }

    @Test
    void offlineHostFailureStillReportsMissingTargetsAndDoesNotStageCachedOnes() throws Exception {
        var zip = assemble(root);
        var project = ProjectBuilder.builder().withProjectDir(root.toFile()).build();
        var task = project.getTasks().register("prepare", CrossInputs.class).get();
        task.getPrepare().set(true);
        task.getOffline().set(true);
        task.getHome().fileValue(root.resolve("missing").toFile());
        task.getHost().set("linux-x64");
        task.getTargets().set(List.of("linux-x64", "windows-x64", "macos-aarch64"));
        task.getCatalog().set(zip.toUri().toString());
        task.getCatalogSha256().set(ArchiveFiles.sha256(zip));
        task.getCache().fileValue(root.resolve("cache").toFile());
        task.getDestination().fileValue(root.resolve("outputs").toFile());
        var message = assertThrows(GradleException.class, task::check).getMessage();
        assertTrue(message.contains("GRAALVM_HOME"));
        assertTrue(message.contains("windows-x64_bin.zip"));
        assertTrue(message.contains("macos-aarch64_bin.tar.gz"));
        assertFalse(Files.exists(root.resolve("outputs")));
    }

    @Test
    void rejectsUnexpectedZipPathsAndOversizedContents() throws IOException {
        for (var name : List.of("../file", "catalog.json")) {
            var path = root.resolve("catalog.zip");
            try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(new byte[name.startsWith("..") ? 1 : Catalog.LIMIT + 1]);
            }
            assertThrows(IOException.class, () -> Catalog.read(path));
        }
    }

    @Test
    void onlyMatchingPlatformAndCeVersionCanSelectAnUpstreamDownload() {
        var target = "linux-x64";
        var data = manifest(target);
        for (var invalid : List.of(data.replace("github.com", "other.example"),
                data.replace("linux-x64_bin", "linux-aarch64_bin"), data.replace("25.", "24."),
                data.replace("GraalVM Community", "Oracle GraalVM"), data.replace(PIN, "../invalid"))) {
            assertThrows(IOException.class, () -> Toolchain.parse(target, invalid.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void offlineCacheChecksPinsOnEveryReadAndBadReplacementsLeaveNoPartialFile() throws Exception {
        var source = Files.write(root.resolve("download"), ABI);
        var cache = new ToolchainCache(root.resolve("cache"), true);
        var remote = URI.create("https://example.invalid/input");
        var pin = ArchiveFiles.sha256(source);
        var missing = assertThrows(IOException.class, () -> cache.fetch(remote, "file", pin, 5));
        assertTrue(missing.getMessage().contains("--offline"));
        var file = cache.fetch(source.toUri(), "file", pin, 5);
        assertEquals(file, cache.fetch(remote, "file", pin, 5));
        Files.write(file, new byte[]{0});
        assertThrows(IOException.class, () -> cache.fetch(remote, "file", pin, 5));
        assertThrows(IOException.class, () -> cache.fetch(source.toUri(), "file", PIN, 5));
        try (var pending = Files.list(root.resolve("cache").resolve(PIN))) {
            assertEquals(0, pending.count());
        }
        assertArrayEquals(ABI, Files.readAllBytes(cache.fetch(source.toUri(), "file", pin, 5)));
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void configurationAndInvalidExplicitHomeNeverFetchOrCompile() throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'counter'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'application'; id 'dev.goldberry.application' }
                goldberry.graalvmHome = layout.projectDirectory.dir('missing')
                """);
        var runner = GradleRunner.create().withPluginClasspath().withProjectDir(root.toFile());
        runner.withArguments("--offline", "help", "-Pgoldberry.crossCatalog=https://example.invalid").build();
        for (var task : List.of("goldberryCrossCheck", "goldberryCrossPrepare")) {
            var result = runner.withArguments(task, "--offline", "-Pgoldberry.targets=windows-x64").buildAndFail();
            assertTrue(result.getOutput().contains("Install GraalVM CE 25+"), result.getOutput());
            assertFalse(result.getOutput().contains(":compileJava"));
        }
    }

    static String manifest(String target) {
        var name = "graalvm-community-jdk-25i6-25.0.5.1_" + target + "_bin"
                + (target.startsWith("windows") ? ".zip" : ".tar.gz");
        return JsonOutput.toJson(Map.of("distribution", "GraalVM Community", "target", target, "graal", "25.6.5.1",
                "source", SOURCE, "java", "25.0.5.1", "sha256", PIN, "abiSha256", Catalog.digest(ABI),
                "url", "https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/" + name));
    }
}
