package dev.goldberry.assets;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class ApplicationResourcesTest {
    @TempDir
    Path directory;

    @Test
    void matchesOnlyListedPathsInTheOwningModule() throws IOException {
        var index = new ApplicationResources(
                Files.writeString(directory.resolve("index"), "java.base\njava/lang/theme.css\n"));
        assertEquals("java/lang/theme.css", index.path(String.class, "theme.css"));
        assertEquals("java/lang/theme.css", index.path(String.class, "/java/lang/theme.css"));
        assertNull(index.path(String.class, "other.css"));
        assertNull(index.path(ApplicationResourcesTest.class, "/java/lang/theme.css"));
    }

    @Test
    void reopensRelocatedDataAndNamesMissingExternalFiles() throws IOException {
        var name = "data/日本語.properties";
        var index = new ApplicationResources(Files.writeString(directory.resolve("index"), "demo\n" + name));
        var root = directory.resolve("Moved app/resources");
        Files.createDirectories(root.resolve("data"));
        var error = assertThrows(IOException.class, () -> index.read(root, name).close());
        assertTrue(error.getMessage().contains("demo/" + name));
        assertTrue(error.getMessage().contains(root.toString()));
        for (var text : new String[] {"first", "second"}) {
            Files.writeString(root.resolve(name), text);
            try (var in = index.read(root, name)) {
                assertEquals(text, new String(in.readAllBytes(), UTF_8));
            }
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void refusesTraversalAndLinksOutsideTheResourceTree() throws IOException {
        var index = new ApplicationResources(Files.writeString(directory.resolve("index"), "demo\ntheme.css\n"));
        var root = Files.createDirectory(directory.resolve("resources"));
        var outside = Files.writeString(directory.resolve("theme.css"), "private");
        Files.createSymbolicLink(root.resolve("theme.css"), outside);
        Files.createSymbolicLink(root.resolve("subdir"), directory);
        assertThrows(IOException.class, () -> index.read(root, "../theme.css").close());
        assertThrows(IOException.class, () -> index.read(root, "theme.css").close());
        assertThrows(
                IOException.class, () -> index.read(root, "subdir/theme.css").close());
        var alias = Files.createSymbolicLink(directory.resolve("linked-root"), directory);
        assertThrows(IOException.class, () -> index.read(alias, "theme.css").close());
    }
}
