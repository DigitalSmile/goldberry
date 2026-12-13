package dev.goldberry.gradle.application.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;

import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// Runs on the publication runner before signing the plugin and handing off the release files.
@EnabledIfSystemProperty(named = "goldberry.releaseArchives", matches = ".+")
class NativeReleaseArchivesTest {
    @Test
    void resolvesEveryReleaseZipWithTheBundledChecksums(@TempDir Path root) throws IOException {
        var inputs = Path.of(System.getProperty("goldberry.releaseArchives"));
        try (var jar = new JarFile(System.getProperty("goldberry.releasePluginJar"));
                var pins = jar.getInputStream(jar.getEntry("dev/goldberry/gradle/application/archive/SHA256SUMS"))) {
            assertArrayEquals(Files.readAllBytes(inputs.resolve("SHA256SUMS")), pins.readAllBytes());
            assertTrue(jar.stream().noneMatch(entry -> entry.getName().matches(".*\\.(zip|a|lib|so|dll|dylib)")));
        }
        try (var files = Files.list(inputs)) {
            assertEquals(8, files.count());
        }
        var offline = new ReleaseArchives(root.resolve("cache"), true);
        for (var target : List.of("linux-x64", "linux-aarch64", "macos-aarch64", "windows-x64")) {
            for (var linkage : target.equals("windows-x64") ? List.of("dynamic") : List.of("dynamic", "static")) {
                var variant = new NativeArchive(GoldberryPluginVersion.current(), target, linkage);
                try (var progress = new BuildProgress(root.resolve("logs"), target, ":nativeReleaseArchives",
                        Logging.getLogger(NativeReleaseArchivesTest.class))) {
                    var out = root.resolve(target).resolve(linkage);
                    variant.install(inputs.resolve(variant.name()), offline, null,
                            List.of("core", "media", "vector", "html"), out, progress);
                    assertTrue(Files.isRegularFile(out.resolve("notices/LICENSE")));
                    assertTrue(Files.isRegularFile(out.resolve("notices/licenses/harfbuzz.txt")));
                    var vector = new Properties();
                    try (var reader = Files.newBufferedReader(out.resolve("vector/vector.properties"))) {
                        vector.load(reader);
                    }
                    assertTrue(Files.isRegularFile(out.resolve("vector").resolve(vector.getProperty("library"))));
                    try (var core = Files.list(out.resolve("core"))) {
                        assertEquals(2, core.count());
                    }
                    progress.success();
                }
            }
        }
    }
}
