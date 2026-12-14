package dev.goldberry.assets;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import dev.goldberry.installation.ApplicationLayout;

/// Opens application resources from their module or the native executable's
/// `resources/` directory. The image records the module and names of external
/// assets. Other modules and JVM launches keep their normal resource lookup.
///
/// ```java
/// try (var in = ApplicationResources.open(MyApp.class, "messages.properties")) {
///     if (in != null) messages.load(in);
/// }
/// ```
///
/// The caller closes each stream. A missing embedded resource returns null.
/// An external entry that cannot be read fails with its logical path and origin.
/// For embedded data in an encapsulated package, open it to `dev.goldberry.core`
/// or supply a reader from the owning module.
///
/// Read more: [Native image](https://goldberry.dev/docs/native.html).
public final class ApplicationResources {
    private static final @Nullable ApplicationResources EXTERNAL = configured();

    private final String module;
    private final Set<String> names;

    ApplicationResources(Path index) throws IOException {
        var lines = Files.readAllLines(index);
        module = lines.getFirst();
        names = Set.copyOf(lines.subList(1, lines.size()));
    }

    private static @Nullable ApplicationResources configured() {
        if (!"buildtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"))) {
            return null;
        }
        var index = System.getProperty("goldberry.externalResources");
        if (index == null) {
            return null;
        }
        try {
            return new ApplicationResources(Path.of(index));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the application resource index " + index, e);
        }
    }

    /// Opens a name relative to `owner` or, with a leading slash, from the module root.
    public static @Nullable InputStream open(Class<?> owner, String name) throws IOException {
        return open(owner, name, () -> owner.getResourceAsStream(name));
    }

    /// Uses the caller's access to embedded resources. Only an indexed external name
    /// in the owning module bypasses `embedded`.
    public static @Nullable InputStream open(Class<?> owner, String name, Supplier<@Nullable InputStream> embedded)
            throws IOException {
        if (EXTERNAL != null) {
            var path = EXTERNAL.path(owner, name);
            if (path != null) {
                return EXTERNAL.read(root(), path);
            }
        }
        return embedded.get();
    }

    /// Opens a root-relative classpath name through its original loader.
    public static @Nullable InputStream open(ClassLoader loader, String name) throws IOException {
        if (EXTERNAL != null
                && EXTERNAL.names.contains(name)
                && ModuleLayer.boot()
                                .findModule(EXTERNAL.module)
                                .map(Module::getClassLoader)
                                .orElse(null)
                        == loader) {
            return EXTERNAL.read(root(), name);
        }
        return loader.getResourceAsStream(name);
    }

    @Nullable
    String path(Class<?> owner, String name) {
        if (owner.getModule().getLayer() != ModuleLayer.boot()
                || !module.equals(owner.getModule().getName())) {
            return null;
        }
        var path = name.startsWith("/")
                ? name.substring(1)
                : owner.getPackageName().replace('.', '/') + "/" + name;
        return names.contains(path) ? path : null;
    }

    private static Path root() throws IOException {
        var command = ProcessHandle.current()
                .info()
                .command()
                .orElseThrow(() -> new IOException("Cannot locate the executable for application resources"));
        return ApplicationLayout.of(Path.of(command)).resources();
    }

    InputStream read(Path root, String name) throws IOException {
        try {
            var file = root.resolve(name).normalize();
            if (!file.startsWith(root) || Files.isSymbolicLink(root)) {
                throw new IOException("Path escapes the resource directory");
            }
            var real = file.toRealPath();
            if (!real.startsWith(root.toRealPath()) || !Files.isRegularFile(real)) {
                throw new IOException("Expected a file inside the resource directory");
            }
            return Files.newInputStream(real, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException e) {
            throw new IOException("Cannot read " + module + "/" + name + " from " + root + ": " + e.getMessage(), e);
        }
    }
}
