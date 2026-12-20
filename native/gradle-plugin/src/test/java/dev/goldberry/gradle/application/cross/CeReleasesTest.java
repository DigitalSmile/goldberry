package dev.goldberry.gradle.application.cross;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import groovy.json.JsonOutput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.HostTarget;

class CeReleasesTest {
    private static final String PIN = "a".repeat(64);

    @Test
    void everyPublishedStandardAndInnovationReleaseIsDiscoveredAcrossPages() throws Exception {
        var first = new ArrayList<Map<String, Object>>(Collections.nCopies(97, Map.of("draft", false,
                "prerelease", false, "tag_name", "jdk-24.0.2")));
        first.add(Map.of("draft", true));
        first.add(Map.of("prerelease", true));
        first.add(release("graal-25.6.5.1", "25i6-25.0.5.1"));
        var pages = List.of(json(first),
                json(List.of(release("jdk-25.0.0", "25.0.0"), release("jdk-26.0.1", "26.0.1"))));
        var releases = CeReleases.discover(page -> pages.get(page - 1));
        assertEquals(List.of("graal-25.6.5.1", "jdk-25.0.0", "jdk-26.0.1"),
                releases.stream().map(row -> row.get("tag")).toList());
        assertEquals("25.6.5.1", releases.get(0).get("version"));
        assertEquals("25", releases.get(0).get("java"));
        assertEquals("", releases.get(1).get("version"));
        assertEquals("25.0.0", releases.get(1).get("java"));
        for (var row : releases) assertEquals(4, ((Map<?, ?>) row.get("assets")).size());
    }

    @Test
    void missingDuplicateOrUnpinnedUpstreamArchivesFailDiscovery() {
        var release = release("jdk-25.0.2", "25.0.2");
        var input = JsonOutput.toJson(List.of(release));
        for (var invalid : List.of(input.replace(PIN, ""), input.replace("windows-x64", "windows-arm64"),
                input.replace("github.com", "mirror.invalid"), input.replace("linux-aarch64", "linux-x64"),
                input.replace("false", "true"), JsonOutput.toJson(List.of(release, release)))) {
            assertThrows(IOException.class, () -> CeReleases.discover(page -> invalid.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void assemblyChecksEachDiscoveredReleaseAndArchiveBeforeReplacingTheZip(@TempDir Path root) throws Exception {
        var standard = release("jdk-25.0.0", "25.0.0");
        var innovation = release("graal-25.6.5.1", "25i6-25.0.5.1");
        var releases = CeReleases.discover(page -> json(List.of(standard, innovation)));
        var zip = ToolchainsTest.assemble(root);
        var previous = Files.readAllBytes(zip);
        assertThrows(IOException.class, () -> Manifests.assemble(root, releases));
        assertArrayEquals(previous, Files.readAllBytes(zip));
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var dir = Files.createDirectory(root.resolve("jdk-25.0.0-" + target));
            var manifest = ToolchainsTest.manifest(target).replace("graal-25.6.5.1", "jdk-25.0.0")
                    .replace("25.6.5.1", "25.0.0").replace("25i6-25.0.5.1", "25.0.0")
                    .replace("25.0.5.1", "25");
            Files.writeString(dir.resolve("manifest.json"), manifest);
            Files.copy(root.resolve("graal-25.6.5.1-" + target + "/abi.zip"), dir.resolve("abi.zip"));
        }
        var catalog = Catalog.read(Manifests.assemble(root, releases));
        assertEquals(2, catalog.releases().size());
        assertEquals(9, catalog.payload().size());
        var changed = JsonOutput.toJson(List.of(standard, innovation)).replaceFirst(PIN, "b".repeat(64));
        var updated = CeReleases.discover(page -> changed.getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> Manifests.assemble(root, updated));
    }

    private static Map<String, Object> release(String tag, String filenameVersion) {
        var assets = new ArrayList<Map<String, String>>();
        for (var platform : HostTarget.values()) {
            var name = "graalvm-community-jdk-" + filenameVersion + "_" + platform.classifier()
                    + (platform == HostTarget.WINDOWS_X64 ? "_bin.zip" : "_bin.tar.gz");
            assets.add(Map.of("name", name, "browser_download_url", Toolchain.DOWNLOAD + tag + "/" + name,
                    "digest", "sha256:" + PIN));
        }
        return Map.of("tag_name", tag, "prerelease", false, "draft", false, "assets", assets);
    }

    private static byte[] json(Object value) {
        return JsonOutput.toJson(value).getBytes(StandardCharsets.UTF_8);
    }
}
