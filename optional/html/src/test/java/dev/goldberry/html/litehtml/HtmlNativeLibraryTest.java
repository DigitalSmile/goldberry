package dev.goldberry.html.litehtml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import dev.goldberry.html.view.HtmlLayoutView;

class HtmlNativeLibraryTest {

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void checksForTheInstalledEngineWithoutLoadingIt(@TempDir Path directory) throws IOException {
        var property = "goldberry.html.libdir";
        var previous = System.getProperty(property);
        System.setProperty(property, directory.toString());
        try {
            var file = directory.resolve(System.mapLibraryName("goldberry_litehtml"));
            assertFalse(HtmlLayoutView.isAvailable());
            var failure = assertThrows(IllegalStateException.class, HtmlNativeLibrary::library);
            assertTrue(failure.getMessage().contains(file.toString()));

            Files.writeString(file, "The presence check does not try to load this file.");
            assertTrue(HtmlLayoutView.isAvailable());
            assertEquals(file, HtmlNativeLibrary.library());
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }
}
