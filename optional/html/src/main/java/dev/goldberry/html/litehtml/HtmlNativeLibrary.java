package dev.goldberry.html.litehtml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Goldberry;
import dev.goldberry.natives.ClassifierJar;
import dev.goldberry.natives.NativePlatform;
import dev.goldberry.natives.packaging.NativeDirectory;

/// Resolves the HTML engine from an override, linked symbols, a private directory or the platform classifier.
public final class HtmlNativeLibrary {

    private static final String LIBRARY_DIRECTORY = "goldberry.html.libdir";
    private static final String LIBRARY_STEM = "goldberry_litehtml";
    private static @Nullable Path extracted;

    private HtmlNativeLibrary() {}

    /// Checks for the engine without loading native code.
    public static boolean isAvailable() {
        try {
            var platform = NativePlatform.current();
            var file = installed(platform);
            if (file != null) {
                return Files.isRegularFile(file);
            }
            if (NativeDirectory.HTML.linked() != null) {
                return true;
            }
            try (var resource = resource(platform)) {
                return resource != null;
            }
        } catch (IOException
                | UncheckedIOException
                | IllegalArgumentException
                | UnsupportedOperationException problem) {
            return false;
        }
    }

    @SuppressWarnings("restricted")
    static SymbolLookup symbols(Arena arena) {
        var linked = NativeDirectory.HTML.linked();
        if (linked != null && System.getProperty(LIBRARY_DIRECTORY) == null) {
            return linked;
        }
        return SymbolLookup.libraryLookup(library(), arena);
    }

    static Path library() {
        var platform = NativePlatform.current();
        var file = installed(platform);
        if (file == null) {
            return extract(platform);
        }
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException(
                    "No HTML engine library at " + file + " (set -D" + LIBRARY_DIRECTORY + " to override)");
        }
        return file;
    }

    private static @Nullable Path installed(NativePlatform platform) {
        var directory = NativeDirectory.HTML.directory(System.getProperty(LIBRARY_DIRECTORY));
        return directory == null ? null : directory.resolve(platform.sharedLibraryFileName(LIBRARY_STEM));
    }

    private static synchronized Path extract(NativePlatform platform) {
        var library = extracted;
        if (library != null) {
            return library;
        }
        try (var resource = resource(platform)) {
            if (resource == null) {
                throw new IllegalStateException("Add dev.goldberry:goldberry-html:" + Goldberry.version() + ":natives-"
                        + platform.classifier() + " to load the HTML engine");
            }
            var directory = Files.createTempDirectory("goldberry-html");
            directory.toFile().deleteOnExit();
            library = directory.resolve(platform.sharedLibraryFileName(LIBRARY_STEM));
            library.toFile().deleteOnExit();
            Files.copy(resource, library);
            extracted = library;
            return library;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not unpack HTML engine natives for " + platform.classifier(), e);
        }
    }

    @SuppressWarnings("resource") // The caller closes the classifier stream.
    private static @Nullable InputStream resource(NativePlatform platform) {
        var target = platform.classifier();
        var path = "/dev/goldberry/html/natives/" + target + "/" + platform.sharedLibraryFileName(LIBRARY_STEM);
        var own = HtmlNativeLibrary.class.getResourceAsStream(path);
        return own != null ? own : ClassifierJar.open(path, "dev.goldberry.html.natives." + target.replace('-', '_'));
    }
}
