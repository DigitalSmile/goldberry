package dev.goldberry.natives;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.log.Startup;
import dev.goldberry.natives.packaging.NativeDirectory;

/// Locates and loads `libgoldberry`, and hands out the symbol lookup every
/// binding is built from.
///
/// `NativeLibrary.get()` loads the library on first call and keeps it for the
/// life of the JVM; [#isAvailable()] answers whether it could be loaded without
/// loading it, which is what a test uses to skip on a machine with no library.
///
/// The `goldberry.native.library` system property overrides any packaged
/// library. Static executables supply their own symbols. Dynamic builds
/// load from a private directory. Other builds unpack the platform classifier
/// into a temporary directory deleted on exit. The global arena keeps shared
/// libraries mapped for the lifetime of their downcall handles.
///
/// Read more:
/// [Native image](https://goldberry.dev/docs/native.html#why-the-library-is-carried-rather-than-linked).
public final class NativeLibrary {

    /// Overrides discovery with an explicit path — used by the build to test
    /// against a locally cross-built library instead of a published jar.
    public static final String LIBRARY_PATH_PROPERTY = "goldberry.native.library";

    private static final Logger LOG = Logs.of(NativeLibrary.class);

    private static final class Holder {
        private static final NativeLibrary INSTANCE = load();
    }

    private final SymbolLookup lookup;
    private final NativePlatform platform;
    private final Path path;

    private NativeLibrary(SymbolLookup lookup, NativePlatform platform, Path path) {
        this.lookup = lookup;
        this.platform = platform;
        this.path = path;
    }

    /// The loaded library, loading it on first call.
    ///
    /// @throws UnsatisfiedLinkError if it cannot be found or loaded
    public static NativeLibrary get() {
        return Holder.INSTANCE;
    }

    /// Where the library lives inside its classifier jar.
    ///
    /// Kept in step with the `nativeJar*` tasks in `native/libgoldberry/build.gradle`;
    /// tested on both sides so a rename cannot silently break loading.
    public static String resourcePath(NativePlatform platform) {
        return "/dev/goldberry/natives/" + platform.classifier() + "/" + platform.libraryFileName();
    }

    /// Opens the classifier jar's library resource, from wherever it is.
    ///
    /// Three lookups, because this class lives in a **named module** and the jar
    /// holding the library is either on the class path or a module nothing
    /// requires: [ClassifierJar] tries this module, the system class loader and
    /// the module path, in that order.
    ///
    /// A native image takes the second branch: it carries the classifier jar's
    /// resource and has no file to point at.
    ///
    /// @param resource an absolute resource name, leading slash and all
    /// @return the open stream, or null when no lookup finds it
    private static InputStream openClassifierResource(String resource) {
        return ClassifierJar.open(NativePlatform.current(), resource);
    }

    public SymbolLookup lookup() {
        return lookup;
    }

    public NativePlatform platform() {
        return platform;
    }

    /// The shared library file or the executable containing the linked symbols.
    public Path path() {
        return path;
    }

    /// Whether the library is present without attempting to load it.
    ///
    /// An explicit [#LIBRARY_PATH_PROPERTY] takes precedence over packaged
    /// libraries, even when the path is invalid or the file is missing.
    public static boolean isAvailable() {
        try {
            var installed = installed();
            if (installed.isPresent()) {
                return Files.isRegularFile(installed.get());
            }
            if (NativeDirectory.CORE.linked() != null) {
                return true;
            }
            try (var in = openClassifierResource(resourcePath(NativePlatform.current()))) {
                return in != null;
            }
        } catch (IOException | InvalidPathException | UnsupportedOperationException e) {
            return false;
        }
    }

    private static Optional<Path> installed() {
        var explicit = System.getProperty(LIBRARY_PATH_PROPERTY);
        if (explicit != null) {
            return Optional.of(Path.of(explicit));
        }
        return Optional.ofNullable(NativeDirectory.CORE.directory(null))
                .map(directory -> directory.resolve(NativePlatform.current().libraryFileName()));
    }

    // Restricted: opening a native library is exactly what this module exists to
    // do. Suppressed per call site rather than module-wide, so an unintended new
    // crossing still shows up as a build failure.
    @SuppressWarnings("restricted")
    private static NativeLibrary load() {
        var platform = NativePlatform.current();
        var installed = installed();
        var linked = NativeDirectory.CORE.linked();
        if (installed.isEmpty() && linked != null) {
            return new NativeLibrary(linked, platform, NativeDirectory.executable());
        }
        var libraryPath = installed.orElseGet(() -> extractFromClasspath(platform));
        if (!Files.isRegularFile(libraryPath)) {
            throw new UnsatisfiedLinkError(
                    "libgoldberry not found at " + libraryPath + " (set -D" + LIBRARY_PATH_PROPERTY + " to override)");
        }

        // Arena.global(): the library stays mapped for the life of the JVM.
        // Unloading it would invalidate every downcall handle in the toolkit,
        // so this is deliberately not scoped.
        var lookup = Startup.time("libgoldberry mapped", () -> SymbolLookup.libraryLookup(libraryPath, Arena.global()));
        // The first question asked of any bug report that starts "it works on my
        // machine": which library, from where.
        LOG.info("loaded libgoldberry for {} from {}", platform.classifier(), libraryPath);
        return new NativeLibrary(lookup, platform, libraryPath);
    }

    /// What the error says when no classifier jar is on the class path: the
    /// dependency to add, as a build file writes it, and the property that
    /// points at a library instead.
    static String missingMessage(NativePlatform platform, String resource) {
        return "No libgoldberry for " + platform.classifier() + " on the classpath"
                + " (expected resource " + resource + ")."
                + " Add " + platform.coordinate() + " as a runtime dependency"
                + " (goldberry-natives with the " + platform.classifier() + " classifier),"
                + " or set -D" + LIBRARY_PATH_PROPERTY + ".";
    }

    private static Path extractFromClasspath(NativePlatform platform) {
        var resource = resourcePath(platform);
        try (InputStream in = openClassifierResource(resource)) {
            if (in == null) {
                throw new UnsatisfiedLinkError(missingMessage(platform, resource));
            }
            Startup.mark("unpacking libgoldberry from the classifier jar");
            var target = ClassifierJar.extract(in, "goldberry-natives", platform.libraryFileName());
            LOG.debug("unpacked {} to {}", resource, target);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to unpack " + resource, e);
        }
    }
}
