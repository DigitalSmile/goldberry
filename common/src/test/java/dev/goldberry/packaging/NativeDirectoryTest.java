package dev.goldberry.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeDirectoryTest {
    @Test
    void relocatesWithTheExecutable(@TempDir Path root) {
        var executable = root.resolve("New Folder/counter.exe");
        assertEquals(root.resolve("New Folder/goldberry-libs/core"), NativeDirectory.CORE.beside(executable));
        assertEquals(root.resolve("New Folder/goldberry-libs/vector"), NativeDirectory.VECTOR.beside(executable));
        assertThrows(IllegalArgumentException.class, () -> NativeDirectory.MEDIA.beside(Path.of("counter")));
    }

    @Test
    void preservesJvmClassifierDiscoveryAndExplicitOverrides() {
        for (var library : NativeDirectory.values()) {
            assertNull(library.directory(null));
            assertEquals(Path.of("local"), library.directory("local"));
        }
    }
}
