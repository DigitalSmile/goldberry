package dev.goldberry.natives.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.MemorySegment;
import java.lang.module.ModuleDescriptor;
import java.lang.reflect.Executable;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.CompiledClasses;

/// The rule this module exists to enforce, checked rather than asserted in prose.
///
/// A raw `MemorySegment` never leaves this module, and the module descriptor is
/// what enforces it: the binding classes live in packages that are not exported,
/// and the wrapper packages that *are* exported traffic in Java types. Each
/// library is split into the wrappers that hold a handle and the enums that hold
/// nothing, and a split like that moves types across an export boundary, which
/// is exactly the size of mistake a compiler does not catch: nothing would
/// complain if a wrapper carrying a `MemorySegment` were carried out with the
/// enums.
///
/// So the boundary is a test. It reads this module's own descriptor and its own
/// class files: no list of package names is written here, which means a package
/// added tomorrow is checked tomorrow.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@DisplayName("the exported native surface")
class ExportedSurfaceTest {

    /// Where this module's compiled classes are. Through [CompiledClasses], which
    /// goes by the code source's URI: the `getPath()` form failed on Windows.
    private static Path classesRoot() {
        return CompiledClasses.mainClassesBeside(ExportedSurfaceTest.class);
    }

    private static ModuleDescriptor descriptor(Path root) {
        var moduleInfo = root.resolve("module-info.class");
        assertTrue(
                Files.isRegularFile(moduleInfo),
                "this module ships a descriptor; nothing below means anything without it");
        try (var in = Files.newInputStream(moduleInfo)) {
            return ModuleDescriptor.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Every class file under `root`, as a binary name.
    private static List<String> classNames(Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".class"))
                    .map(root::relativize)
                    .map(Path::toString)
                    .map(name -> name.substring(0, name.length() - ".class".length()))
                    .map(name -> name.replace(java.io.File.separatorChar, '.'))
                    .filter(name -> !name.equals("module-info"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String packageOf(String binaryName) {
        var dot = binaryName.lastIndexOf('.');
        return dot < 0 ? "" : binaryName.substring(0, dot);
    }

    private static Set<String> exportedPackages() {
        var root = classesRoot();
        return descriptor(root).exports().stream()
                .filter(e -> !e.isQualified())
                .map(ModuleDescriptor.Exports::source)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Test
    @DisplayName("carries no MemorySegment in any signature an application can reach")
    void noForeignMemoryInTheExportedSurface() throws ClassNotFoundException {
        var root = classesRoot();
        var exported = exportedPackages();
        var leaks = new ArrayList<String>();

        for (var name : classNames(root)) {
            if (!exported.contains(packageOf(name))) {
                continue;
            }
            var type = Class.forName(name, false, ExportedSurfaceTest.class.getClassLoader());
            if (!isReachable(type)) {
                continue;
            }
            for (var field : type.getDeclaredFields()) {
                if (isReachable(field.getModifiers()) && field.getType() == MemorySegment.class) {
                    leaks.add(name + "." + field.getName());
                }
            }
            Stream.<Executable[]>of(type.getDeclaredMethods(), type.getDeclaredConstructors())
                    .flatMap(Stream::of)
                    .filter(m -> isReachable(m.getModifiers()))
                    .forEach(m -> {
                        if (mentionsSegment(m)) {
                            leaks.add(name + "." + m.getName() + "(...)");
                        }
                    });
        }

        assertTrue(
                leaks.isEmpty(),
                "these are reachable from outside :natives and traffic in raw foreign memory, "
                        + "which is the one thing the native boundary forbids: " + leaks);
    }

    /// A member an application could actually call: `public` or `protected`, on a
    /// type that is itself public. Package-private members of a public class in an
    /// exported package are invisible outside their package, so they are not part
    /// of the surface.
    private static boolean isReachable(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static boolean isReachable(Class<?> type) {
        for (var t = type; t != null; t = t.getEnclosingClass()) {
            if (!isReachable(t.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    private static boolean mentionsSegment(Executable member) {
        if (member instanceof java.lang.reflect.Method method && method.getReturnType() == MemorySegment.class) {
            return true;
        }
        for (var parameter : member.getParameterTypes()) {
            if (parameter == MemorySegment.class) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("keeps the holders themselves out of reach")
    void holderPackagesAreNotExported() throws ClassNotFoundException {
        var root = classesRoot();
        var exported = exportedPackages();
        var leaked = new ArrayList<String>();
        var found = 0;

        for (var name : classNames(root)) {
            if (!name.endsWith("Calls") && !name.contains("Calls$")) {
                continue;
            }
            found++;
            if (exported.contains(packageOf(name))) {
                leaked.add(name);
            }
        }

        assertTrue(
                found > 100,
                "found only " + found + " holder classes; this test discovers them by walking the "
                        + "compiled classes, and finding almost none means it checks nothing");
        assertTrue(
                leaked.isEmpty(),
                "a holder's `call` takes and returns raw addresses, and its package is what "
                        + "--initialize-at-build-time names. Exporting one puts the "
                        + "foreign boundary in an application's reach: " + leaked);
    }

    @Test
    @DisplayName("exports every wrapped library to :core and to nobody else")
    void wrappedLibrariesAreSealed() {
        // An application module that names a `BlendPath`, a `StyleLength` or a
        // `hb_buffer` does not compile. Only `:core` can, and `:core` is where
        // the foreign boundary is supposed to end.
        var mustBeQualified = List.of(
                "dev.goldberry.natives.blend2d",
                "dev.goldberry.natives.blend2d.enums",
                "dev.goldberry.natives.blend2d.error",
                "dev.goldberry.natives.yoga",
                "dev.goldberry.natives.yoga.style",
                "dev.goldberry.natives.yoga.measure",
                "dev.goldberry.natives.harfbuzz",
                "dev.goldberry.natives.harfbuzz.enums");

        // md4c is sealed the same way and to a different module: Markdown is
        // `goldberry-html`'s dependency rather than the toolkit's, so neither an
        // application nor `:core` can name a `MarkdownEvent`.
        var sealedTo = new LinkedHashMap<String, Set<String>>();
        for (var name : mustBeQualified) {
            sealedTo.put(name, Set.of("dev.goldberry.core"));
        }
        sealedTo.put("dev.goldberry.natives.md4c", Set.of("dev.goldberry.html"));
        sealedTo.put("dev.goldberry.natives.md4c.enums", Set.of("dev.goldberry.html"));
        // SDL's audio streams, for goldberry-media's sink and goldberry-mic's
        // recordings; its cameras and device events, for the two capture modules.
        sealedTo.put("dev.goldberry.natives", Set.of("dev.goldberry.html"));
        sealedTo.put(
                "dev.goldberry.natives.sdl.audio",
                Set.of("dev.goldberry.core", "dev.goldberry.media", "dev.goldberry.mic"));
        sealedTo.put("dev.goldberry.natives.sdl.camera", Set.of("dev.goldberry.camera"));
        sealedTo.put("dev.goldberry.natives.sdl.device", Set.of("dev.goldberry.mic", "dev.goldberry.camera"));
        // SDL_GPU, to the two modules built on it and no third: `:core` claims
        // windows and presents, `:gpu` is the public API. An application reaches
        // it only through `:gpu`.
        sealedTo.put("dev.goldberry.natives.sdl.gpu", Set.of("dev.goldberry.core", "dev.goldberry.gpu"));
        // The system's Vulkan, to the two modules that make a device with it:
        // `:media` decodes video on one, `:gpu` traces rays on one.
        sealedTo.put("dev.goldberry.natives.vulkan", Set.of("dev.goldberry.media", "dev.goldberry.gpu"));
        sealedTo.put("dev.goldberry.natives.vulkan.calls", Set.of("dev.goldberry.media", "dev.goldberry.gpu"));

        var descriptor = descriptor(classesRoot());
        var open = exportedPackages();
        var leaked = sealedTo.keySet().stream().filter(open::contains).toList();

        assertTrue(
                leaked.isEmpty(),
                "a wrapped library exported unqualified is reachable by every application that "
                        + "requires :widgets, which is how `paint.Box` came to be typed on Yoga: " + leaked);

        // And that they are exported at all, to the one module that may read
        // them -- an export silently deleted would pass the check above.
        sealedTo.forEach((name, readers) -> {
            var targets = descriptor.exports().stream()
                    .filter(e -> e.source().equals(name))
                    .flatMap(e -> e.targets().stream())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            assertEquals(readers, targets, name + " should be exported to " + readers + " and to nobody else");
        });
    }

    @Test
    @DisplayName("keeps a wrapped library's binding classes package-private")
    void wrappedLibraryBindingsAreNotPublic() throws ClassNotFoundException {
        // Blend2D, Yoga and HarfBuzz are reached only through wrappers that own
        // the handle -- `BlendContext`, `YogaNode`, `ShapedFont` -- so their
        // binding classes are package-private and there is no second way in.
        //
        // SDL is deliberately not in this list: `:core` drives it directly, which
        // is why `Sdl` and `SdlVideo` are public. What keeps *that* safe is the
        // check above -- they traffic in `SdlWindowHandle`, never in an address.
        var wrapped = List.of(
                "dev.goldberry.natives.blend2d", "dev.goldberry.natives.yoga", "dev.goldberry.natives.harfbuzz");

        var root = classesRoot();
        var wrong = new ArrayList<String>();
        var found = 0;

        for (var name : classNames(root)) {
            if (!wrapped.contains(packageOf(name))) {
                continue;
            }
            var type = Class.forName(name, false, ExportedSurfaceTest.class.getClassLoader());
            var holdsCalls = Stream.of(type.getDeclaredFields())
                    .anyMatch(f -> f.getType().getSimpleName().endsWith("Calls"));
            if (!holdsCalls) {
                continue;
            }
            found++;
            if (Modifier.isPublic(type.getModifiers())) {
                wrong.add(name);
            }
        }

        assertTrue(
                found >= 7,
                "found only " + found + " binding classes across " + wrapped
                        + "; this test discovers them by their `…Calls` field, and finding almost "
                        + "none means it checks nothing");
        assertTrue(
                wrong.isEmpty(),
                "these are public, so there is a way to the library that does not go through the "
                        + "wrapper that owns the handle: " + wrong);
    }
}
