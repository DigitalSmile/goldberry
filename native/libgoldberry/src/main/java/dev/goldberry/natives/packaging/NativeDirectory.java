package dev.goldberry.natives.packaging;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongUnaryOperator;

import org.jspecify.annotations.Nullable;

import dev.goldberry.installation.ApplicationLayout;

/// Native libraries selected by the image builder. Static builds retain the
/// lookup functions and layout tables. The running process supplies addresses
/// and the executable path, so an image can move after linking.
///
/// Read more: [Native image](https://goldberry.dev/docs/native.html).
public enum NativeDirectory {
    /// The main library and the optional web view shim.
    CORE(null),
    /// The media codecs and their layout table.
    MEDIA("media-layout.properties"),
    /// The vector renderer and its build properties.
    VECTOR("vector.properties"),
    /// The optional HTML engine.
    HTML(null);

    private static final boolean DYNAMIC = buildingImage() && Boolean.getBoolean("goldberry.dynamicLibraries");

    @SuppressWarnings("ImmutableEnumChecker") // The generated C function bridge has no fields.
    private final @Nullable LongUnaryOperator address;

    private final @Nullable String layout;

    NativeDirectory(@Nullable String sidecar) {
        var root = buildingImage() ? System.getProperty("goldberry.staticLibraries") : null;
        var directory = root == null ? null : Path.of(root).resolve(name().toLowerCase(Locale.ROOT));
        if (directory == null || !Files.isDirectory(directory)) {
            address = null;
            layout = null;
            return;
        }
        try {
            // Only the image builder has GraalVM's CFunction API and the generated bridges.
            address = Class.forName("dev.goldberry.link." + name())
                    .asSubclass(LongUnaryOperator.class)
                    .getConstructor()
                    .newInstance();
            layout = sidecar == null ? null : Files.readString(directory.resolve(sidecar));
        } catch (ReflectiveOperationException | IOException failure) {
            throw new IllegalStateException("Cannot link Goldberry library in " + directory, failure);
        }
    }

    private static boolean buildingImage() {
        return "buildtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"));
    }

    /// The linked library's private symbols, or null when this library is not linked.
    public @Nullable SymbolLookup linked() {
        return address == null ? null : lookup(address);
    }

    static SymbolLookup lookup(LongUnaryOperator address) {
        return name -> {
            if (name.indexOf('\0') >= 0) {
                return Optional.empty();
            }
            try (var arena = Arena.ofConfined()) {
                var value = address.applyAsLong(arena.allocateFrom(name).address());
                return value == 0 ? Optional.empty() : Optional.of(MemorySegment.ofAddress(value));
            }
        };
    }

    /// The UTF-8 properties captured from the linked Media or Vector archive.
    public String layout() {
        return Objects.requireNonNull(layout, "No linked layout for " + name());
    }

    /// An explicit override, the installed directory, or null for classifier discovery.
    public @Nullable Path directory(@Nullable String override) {
        if (override != null) {
            return Path.of(override);
        }
        if (!DYNAMIC) {
            return null;
        }
        return beside(executable());
    }

    /// The executable containing the linked library or owning its private directory.
    public static Path executable() {
        var command = ProcessHandle.current()
                .info()
                .command()
                .orElseThrow(() -> new IllegalStateException("Cannot locate the executable for Goldberry libraries"));
        return Path.of(command);
    }

    Path beside(Path executable) {
        return ApplicationLayout.of(executable).libraries(name().toLowerCase(Locale.ROOT));
    }

    /// Locates bundle data or uses the library directory for overrides and unpacked classifiers.
    public Path layoutDirectory(Path directory) {
        if (DYNAMIC) {
            var layout = ApplicationLayout.of(executable());
            var module = name().toLowerCase(Locale.ROOT);
            if (directory.equals(layout.libraries(module))) {
                return layout.libraryData(module);
            }
        }
        return directory;
    }
}
