package dev.goldberry.build.release;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.build.natives.NativeTarget;
import dev.goldberry.build.repository.Repository;

class NativeReleaseArchivesTest {
    @Test
    void packagesEveryQualifiedVariantAndPinsTheExactBytes(@TempDir Path root) throws Exception {
        var statics = root.resolve("static");
        var archives = new NativeReleaseArchives(root, root, root, root, statics, Repository.root());
        for (var target : NativeTarget.ALL) {
            var id = target.id();
            var shared = Files.createDirectories(root.resolve(id));
            for (var module : List.of("core", "webview", "media", "vector", "html")) {
                var stem = switch (module) {
                    case "core" -> "goldberry";
                    case "html" -> "goldberry_litehtml";
                    default -> "goldberry-" + module;
                };
                Files.writeString(shared.resolve(target.library().replace("goldberry", stem)), module);
                if (!id.equals("windows-x64")) {
                    var directory = Files.createDirectories(statics.resolve(module + "-static-" + id));
                    Files.writeString(directory.resolve("lib" + stem + ".a"), "!<arch>\n" + module);
                }
            }
            for (var file : List.of("vector.properties", "media-layout.properties", "gumbo-LICENSE.txt",
                    "litehtml-LICENSE.txt", "media-NOTICE.txt", "vector-NOTICE.txt")) {
                Files.writeString(shared.resolve(file), id);
            }
        }
        var out = root.resolve("release");
        archives.write("2026.4", out);
        var pins = out.resolve("SHA256SUMS");
        var rows = Files.readAllLines(pins);
        assertEquals(7, rows.size());
        for (var row : rows) {
            var name = row.substring(66);
            assertFalse(name.contains("windows-x64-static"));
            var path = out.resolve(name);
            var hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
            assertEquals(HexFormat.of().formatHex(hash), row.substring(0, 64));
            try (var zip = new ZipFile(path.toFile())) {
                var manifest = new Properties();
                try (var input = zip.getInputStream(zip.getEntry("manifest.properties"))) {
                    manifest.load(input);
                }
                assertEquals("goldberry-2026.4-" + manifest.getProperty("target") + "-"
                        + manifest.getProperty("linkage") + ".zip", name);
                assertEquals(manifest.getProperty("target").startsWith("linux-"),
                        List.of(manifest.getProperty("systemLibraries").split(",")).contains("rt"));
                var paths = zip.stream().map(entry -> entry.getName()).skip(1).toList();
                assertEquals(paths, List.of(manifest.getProperty("files").split(",")));
                assertTrue(paths.containsAll(List.of("notices/licenses/sdl3.txt", "notices/NOTICE",
                        "vector/vector.properties", "media/media-layout.properties", "notices/litehtml-LICENSE.txt")));
                assertEquals(name.endsWith("-static.zip") ? 5 : 0, paths.stream().filter(p -> p.endsWith(".a")).count());
            }
        }
        var original = Files.readAllBytes(pins);
        var stale = Files.writeString(out.resolve("goldberry-2026.3-linux-x64-static.zip"), "previous");
        archives.write("2026.4", out);
        assertFalse(Files.exists(stale));
        assertArrayEquals(original, Files.readAllBytes(pins));
        Files.writeString(statics.resolve("core-static-linux-x64/libgoldberry.a"), "!<thin>\n");
        assertThrows(IOException.class, () -> archives.write("2026.4", out));
        assertFalse(Files.exists(pins));
    }
}
