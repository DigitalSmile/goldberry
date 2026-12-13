package dev.goldberry.gradle.application.nativeimage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResourcePlacementTest {
    @TempDir
    Path directory;

    @Test
    void hybridMovesOnlySelectedResourcesAndKeepsTheImageStableAcrossExternalEdits() throws IOException {
        var filtered = directory.resolve("app.jar");
        var resources = directory.resolve("resources");
        var selected = List.of("images/*.png");
        var external = List.of("images/**", "themes/**");
        var original = jar("light", "themes/main.css", "images/logo.png", "images/nested/logo.png", "main.kdl");
        assertEquals(List.of("images/logo.png", "themes/main.css"),
                ResourcePlacement.stage(original, filtered, resources, selected, external));
        assertEquals("light", Files.readString(resources.resolve("themes/main.css")));
        assertEquals("images/logo.png", Files.readString(resources.resolve("images/logo.png")));
        try (var jar = new JarFile(filtered.toFile())) {
            assertEquals(List.of("images/nested/logo.png", "main.kdl"), jar.stream().map(JarEntry::getName).toList());
        }

        var changed = jar("dark theme", "main.kdl", "images/nested/logo.png", "images/logo.png", "themes/main.css");
        var next = directory.resolve("next.jar");
        ResourcePlacement.stage(changed, next, directory.resolve("next"), selected, external);
        assertEquals("dark theme", Files.readString(directory.resolve("next/themes/main.css")));
        assertArrayEquals(Files.readAllBytes(filtered), Files.readAllBytes(next));
    }

    @Test
    void evenARecursiveWildcardLeavesClassesAndMetadataInTheModule() throws IOException {
        var input = jar("dark", "app/Main.class", "module-info.class", "META-INF/native-image/app.json",
                "META-INF/versions/25/theme.css", "app/main.kdl", "messages.properties", "themes/main.css");
        var output = directory.resolve("app.jar");
        assertEquals(List.of("app/main.kdl", "messages.properties", "themes/main.css"),
                ResourcePlacement.stage(input, output, directory.resolve("resources"), List.of("**"), List.of("**")));
        try (var jar = new JarFile(output.toFile())) {
            assertEquals(List.of("META-INF/native-image/app.json", "META-INF/versions/25/theme.css",
                    "app/Main.class", "module-info.class"), jar.stream().map(JarEntry::getName).toList());
        }
    }

    @Test
    void matchesPathLevelsAndEscapedLiterals() {
        var matches = ResourcePlacement.matches(List.of("data/**/*.txt", "images/\\[hi\\].png"));
        assertTrue(matches.test("data/name.txt"));
        assertTrue(matches.test("data/a/b/name.txt"));
        assertFalse(matches.test("data/name-txt"));
        assertTrue(matches.test("images/[hi].png"));
        assertFalse(matches.test("images/i.png"));
        assertFalse(ResourcePlacement.matches(List.of("data/**.txt")).test("data/a/b/name.txt"));
        assertThrows(IllegalArgumentException.class, () -> ResourcePlacement.matches(List.of("a/***")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../out.css", "a/../../out.css", "/out.css", "C:/out.css", "a\\out.css",
            "a/./out.css", "a//out.css", "a\nout.css", "a\rout.css", "a\tout.css"})
    void rejectsUnsafeNames(String name) throws IOException {
        var input = jar("unsafe", name);
        var failure = assertThrows(IOException.class, () -> ResourcePlacement.stage(input, directory.resolve("app.jar"),
                directory.resolve("resources"), List.of(), List.of("**")));
        assertFalse(failure.getMessage().chars().anyMatch(Character::isISOControl));
        assertFalse(Files.exists(directory.resolve("out.css")));
    }

    @Test
    void refusesToOverwriteAnExistingResource() throws IOException {
        var resources = Files.createDirectory(directory.resolve("resources"));
        var existing = Files.writeString(resources.resolve("main.css"), "existing");
        var input = jar("unsafe", "main.css");
        assertThrows(IOException.class, () -> ResourcePlacement.stage(input, directory.resolve("app.jar"),
                resources, List.of(), List.of("**")));
        assertEquals("existing", Files.readString(existing));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void neverWritesThroughAnExistingDirectoryLink() throws IOException {
        var resources = Files.createDirectory(directory.resolve("resources"));
        Files.createSymbolicLink(resources.resolve("themes"), directory);
        var input = jar("unsafe", "themes/main.css");
        assertThrows(IOException.class, () -> ResourcePlacement.stage(input, directory.resolve("app.jar"),
                resources, List.of(), List.of("**")));
        assertFalse(Files.exists(directory.resolve("main.css")));
    }

    private Path jar(String theme, String... names) throws IOException {
        var path = Files.createTempFile(directory, "woven", ".jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(path))) {
            for (var name : names) {
                var entry = new JarEntry(name);
                entry.setTime(1600000000000L + 10000L * theme.length());
                jar.putNextEntry(entry);
                jar.write((name.equals("themes/main.css") ? theme : name).getBytes(UTF_8));
                jar.closeEntry();
            }
        }
        return path;
    }
}
