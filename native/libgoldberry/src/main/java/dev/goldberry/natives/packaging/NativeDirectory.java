package dev.goldberry.natives.packaging;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongUnaryOperator;

import org.jspecify.annotations.Nullable;

import dev.goldberry.installation.ApplicationLayout;
import dev.goldberry.temporary.TemporaryFiles;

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
    private final @Nullable String sidecar;

    NativeDirectory(@Nullable String sidecar) {
        this.sidecar = sidecar;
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

    /// Opens a Media or Vector classifier using its module's resource lookup.
    /// An absent sidecar means no classifier. A missing library beside a
    /// sidecar is an incomplete bundle. Closes both streams on every exit.
    public @Nullable Path unpack(String library, Function<String, @Nullable InputStream> resource) throws IOException {
        var metadata = Objects.requireNonNull(sidecar, "No classifier sidecar for " + name());
        try (var properties = resource.apply(metadata)) {
            if (properties == null) {
                return null;
            }
            try (var binary = resource.apply(library)) {
                if (binary == null) {
                    throw new IOException("the natives jar has no " + library);
                }
                var prefix = "goldberry-" + name().toLowerCase(Locale.ROOT);
                return extract(prefix, Map.of(metadata, properties, library, binary));
            }
        }
    }

    /// Copies a classifier's library and optional sidecar into a new private
    /// directory kept until process exit. The caller owns the input streams.
    /// A failed extraction removes only the files it created.
    public static Path extract(String prefix, Map<String, ? extends InputStream> files) throws IOException {
        return extractInto(Files.createTempDirectory(prefix), files);
    }

    static Path extractInto(Path directory, Map<String, ? extends InputStream> files) throws IOException {
        var created = new ArrayList<Path>();
        var digests = new LinkedHashMap<Path, byte[]>();
        created.add(directory);
        try {
            for (var entry : files.entrySet()) {
                var name = entry.getKey();
                var file = Path.of(name);
                if (file.getRoot() != null
                        || !name.equals(file.getFileName().toString())
                        || name.isBlank()
                        || name.equals(".")
                        || name.equals("..")) {
                    throw new IllegalArgumentException("expected a library file name");
                }
                var target = directory.resolve(file);
                var digest = TemporaryFiles.sha256();
                try (var output = new DigestOutputStream(
                        Files.newOutputStream(target, StandardOpenOption.CREATE_NEW), digest)) {
                    created.add(target);
                    entry.getValue().transferTo(output);
                }
                digests.put(target, digest.digest());
            }
            TemporaryFiles.keepUntilExit(digests, directory);
            return directory;
        } catch (IOException | RuntimeException failure) {
            TemporaryFiles.discard(failure, created.toArray(Path[]::new));
            throw failure;
        }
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
