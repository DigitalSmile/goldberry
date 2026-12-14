package dev.goldberry.installation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplicationLayoutTest {
    @Test
    void resolvesBothKindsOfDataFromTheRelocatedBundle(@TempDir Path moved) {
        var contents = moved.resolve("New Folder/Counter.app/Contents");
        var layout = ApplicationLayout.of(contents.resolve("MacOS/counter"));
        assertEquals(contents.resolve("Resources/resources"), layout.resources());
        assertEquals(contents.resolve("Frameworks"), layout.libraries("core"));
        assertEquals(contents.resolve("Frameworks"), layout.libraries("media"));
        assertEquals(contents.resolve("Resources/goldberry-libs/media"), layout.libraryData("media"));
        assertEquals(contents.resolve("Resources/goldberry-libs/vector"), layout.libraryData("vector"));
    }

    @Test
    void keepsFlatDirectoriesEvenWithSimilarNames(@TempDir Path moved) {
        for (var parent : new String[] {"Counter", "Contents/MacOS", "Counter.app/MacOS", "Counter.app/Contents"}) {
            var directory = moved.resolve(parent);
            var layout = ApplicationLayout.of(directory.resolve("counter"));
            assertEquals(directory.resolve("resources"), layout.resources());
            assertEquals(directory.resolve("goldberry-libs/core"), layout.libraries("core"));
            assertEquals(layout.libraries("vector"), layout.libraryData("vector"));
        }
        assertThrows(IllegalArgumentException.class, () -> ApplicationLayout.of(Path.of("counter")));
    }
}
