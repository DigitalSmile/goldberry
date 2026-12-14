package dev.goldberry.natives.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeDirectoryTest {
    @Test
    void relocatesWithTheExecutable(@TempDir Path root) {
        var executable = root.resolve("New Folder/counter.exe");
        assertEquals(root.resolve("New Folder/goldberry-libs/core"), NativeDirectory.CORE.beside(executable));
        assertEquals(root.resolve("New Folder/goldberry-libs/vector"), NativeDirectory.VECTOR.beside(executable));
        var bundle = root.resolve("New Folder/Counter.app/Contents");
        assertEquals(bundle.resolve("Frameworks"), NativeDirectory.MEDIA.beside(bundle.resolve("MacOS/counter")));
        assertThrows(IllegalArgumentException.class, () -> NativeDirectory.MEDIA.beside(Path.of("counter")));
    }

    @Test
    void preservesJvmClassifierDiscoveryAndExplicitOverrides() {
        for (var library : NativeDirectory.values()) {
            assertNull(library.directory(null));
            assertNull(library.linked());
            assertEquals(Path.of("local"), library.directory("local"));
            assertEquals(Path.of("local"), library.layoutDirectory(Path.of("local")));
        }
    }

    @Test
    void mapsLinkedAddressesAndRejectsMissingOrTruncatedNames() {
        var lookup = NativeDirectory.lookup(name -> 1234);
        assertEquals(1234, lookup.find("data").orElseThrow().address());
        assertTrue(lookup.find("data\0suffix").isEmpty());
        assertTrue(NativeDirectory.lookup(name -> 0).find("unknown").isEmpty());
    }
}
