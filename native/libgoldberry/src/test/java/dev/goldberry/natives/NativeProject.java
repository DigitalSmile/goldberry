package dev.goldberry.natives;

import java.nio.file.Files;
import java.nio.file.Path;

/// Locates the native source tree for tests run from Gradle or an IDE.
public final class NativeProject {

    private static final Path CHECKOUT_PATH = Path.of("native", "libgoldberry");
    private static final Path EXPORT_LIST = Path.of("src/main/cmake/exports/goldberry.symbols");

    private NativeProject() {}

    /// The project directory containing the bindings and the CMake superbuild.
    public static Path directory() {
        return locate(Path.of(""));
    }

    /// The native superbuild's source directory.
    public static Path cmakeDirectory() {
        return directory().resolve("src/main/cmake");
    }

    /// The repository containing the native project, version catalog and example.
    public static Path repositoryRoot() {
        return directory().resolve("../..").normalize();
    }

    static Path locate(Path start) {
        for (var directory = start.toAbsolutePath().normalize(); directory != null; directory = directory.getParent()) {
            if (Files.isRegularFile(directory.resolve(EXPORT_LIST))) {
                return directory;
            }
            var nested = directory.resolve(CHECKOUT_PATH);
            if (Files.isRegularFile(nested.resolve(EXPORT_LIST))) {
                return nested;
            }
        }
        throw new IllegalStateException("Cannot find " + CHECKOUT_PATH.resolve(EXPORT_LIST) + " at or above " + start);
    }
}
