package dev.goldberry.packaging;

import java.nio.file.Path;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/// The private library directories of a dynamically packaged executable.
/// The plugin initializes this enum in the image builder. Only the linkage
/// choice is fixed there. The running process supplies the executable path.
///
/// Read more: [Native image](https://goldberry.dev/docs/native.html).
public enum NativeDirectory {
    /// The main library and the optional web view shim.
    CORE,
    /// The media codecs and their layout table.
    MEDIA,
    /// The vector renderer and its build properties.
    VECTOR,
    /// The optional HTML engine.
    HTML;

    private static final boolean DYNAMIC = "buildtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"))
            && Boolean.getBoolean("goldberry.dynamicLibraries");

    /// An explicit override, the installed directory, or null for classifier discovery.
    public @Nullable Path directory(@Nullable String override) {
        if (override != null) {
            return Path.of(override);
        }
        if (!DYNAMIC) {
            return null;
        }
        var command = ProcessHandle.current()
                .info()
                .command()
                .orElseThrow(() -> new IllegalStateException("Cannot locate the executable for Goldberry libraries"));
        return beside(Path.of(command));
    }

    Path beside(Path executable) {
        if (!executable.isAbsolute() || executable.getFileName() == null) {
            throw new IllegalArgumentException("Expected an absolute executable path");
        }
        return executable.resolveSibling("goldberry-libs").resolve(name().toLowerCase(Locale.ROOT));
    }
}
