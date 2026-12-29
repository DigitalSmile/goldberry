package dev.goldberry.natives.metadata;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.CompiledClasses;
import dev.goldberry.natives.Downcalls;
import dev.goldberry.natives.NativeProject;
import dev.goldberry.natives.desktop.macos.ObjC;
import dev.goldberry.natives.glib.GlibLog;
import dev.goldberry.natives.layout.Layouts;
import dev.goldberry.natives.sdl.SdlLog;
import dev.goldberry.natives.sdl.desktop.SdlClipboard;
import dev.goldberry.natives.sdl.desktop.SdlTray;
import dev.goldberry.natives.sdl.desktop.calls.SdlClipboardCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuComputeCalls.DispatchGPUComputeIndirect;
import dev.goldberry.natives.sdl.media.calls.SdlCameraCalls;
import dev.goldberry.natives.sdl.window.calls.SdlWindowCalls;
import dev.goldberry.natives.yoga.MeasureCallback;

/// [ForeignSurface] is complete or it is worthless: a holder it does not
/// initialise is a `MissingForeignRegistrationError` on somebody's desktop, on
/// the first screen that reaches it.
@DisplayName("the foreign surface")
class ForeignSurfaceTest {

    @Test
    @DisplayName("the generated holder index matches the compiled classes in sorted order")
    void indexMatchesClasses() throws IOException {
        var root = CompiledClasses.mainClassesBeside(ForeignSurfaceTest.class);
        try (var files = Files.walk(root)) {
            var expected = files.filter(file -> file.toString().endsWith(".class"))
                    .map(root::relativize)
                    .map(ForeignSurfaceTest::binaryName)
                    .filter(ForeignSurface::inHolderPackage)
                    .sorted()
                    .toList();
            assertEquals(expected, ForeignSurface.holderClassNames());
        }
    }

    @Test
    @DisplayName("lists every class in the holder packages, nested holders included")
    void listsTheHolders() {
        var names = ForeignSurface.holderClassNames();
        assertAll(
                () -> assertTrue(names.size() > 100, "found only " + names.size()),
                () -> assertTrue(names.stream().allMatch(ForeignSurface::inHolderPackage), names.toString()),
                () -> assertTrue(
                        names.contains("dev.goldberry.natives.md4c.calls.MarkdownCalls$Parse"),
                        "the Markdown parser's holder, which is the one the showcase's trace never reached"),
                () -> assertEquals(
                        List.of(),
                        Stream.of(
                                        SdlClipboardCalls.class,
                                        DispatchGPUComputeIndirect.class,
                                        SdlCameraCalls.class,
                                        SdlWindowCalls.class)
                                .map(Class::getName)
                                .filter(name -> !names.contains(name))
                                .toList(),
                        "SDL holder groups missing from the foreign surface"),
                () -> assertFalse(names.stream().anyMatch(name -> name.endsWith("module-info"))));
    }

    @Test
    @DisplayName("a holder package is one that ends in .calls, wherever it sits")
    void holderPackages() {
        assertAll(
                () -> assertTrue(ForeignSurface.inHolderPackage("a.b.calls.X")),
                () -> assertTrue(ForeignSurface.inHolderPackage("a.b.calls.X$Y")),
                () -> assertFalse(ForeignSurface.inHolderPackage("a.b.calls")),
                () -> assertFalse(ForeignSurface.inHolderPackage("a.b.callsx.X")),
                () -> assertFalse(ForeignSurface.inHolderPackage("X")));
    }

    @Test
    @DisplayName("knows the Markdown parser's downcall without any run having parsed Markdown")
    void downcallsIncludeTheUnreached() {
        var downcalls = ForeignSurface.downcalls();
        assertAll(
                () -> assertTrue(downcalls.size() > 50, "found only " + downcalls.size()),
                () -> assertTrue(downcalls.contains(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT))),
                () -> assertEquals(
                        downcalls.size(),
                        new TreeSet<>(downcalls.stream().map(Object::toString).toList()).size(),
                        "no descriptor twice"));
    }

    /// Every holder's `FD_…` handle has a shape, and that shape has to be one
    /// of the descriptors reported — which is what says the registry saw the
    /// holder's initialiser rather than somebody else's.
    @Test
    @DisplayName("reports a descriptor for every holder's handle")
    void everyHandleIsCovered() throws ClassNotFoundException {
        var downcalls = ForeignSurface.downcalls();
        var uncovered = new ArrayList<String>();
        for (var name : ForeignSurface.holderClassNames()) {
            var holder = Class.forName(name, false, ForeignSurfaceTest.class.getClassLoader());
            var handle = handleOf(holder);
            if (handle == null) {
                continue;
            }
            // The address comes first on an unbound handle; the C arguments after.
            var type = handle.type().dropParameterTypes(0, 1);
            if (downcalls.stream()
                    .noneMatch(descriptor -> ForeignSurface.carriers(descriptor).equals(type))) {
                uncovered.add(name + " " + type);
            }
        }
        assertEquals(List.of(), uncovered);
    }

    @Test
    @DisplayName("declares the upcall shapes, including Yoga measurement and baseline")
    void upcalls() {
        var upcalls = ForeignSurface.upcalls();
        assertAll(
                // The fifteenth is a web view's cookie change answered: a request
                // number and a count. The sixteenth is a Windows window procedure,
                // the seventeenth the X error handler a global shortcut's grab is
                // made under, the eighteenth the Carbon handler of a macOS hotkey,
                // the nineteenth libwayland's dispatcher, every event of a drag
                // out's proxies. The last six are the COM methods a Windows
                // drag out's objects answer that no earlier shape covers, and
                // the last three a macOS drag out's source object, two of them
                // taking an NSPoint by value.
                () -> assertEquals(29, upcalls.size(), upcalls.toString()),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_FLOAT, ADDRESS, JAVA_FLOAT, JAVA_FLOAT)),
                        "Yoga's baseline"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ObjC.POINT, JAVA_LONG)),
                        "NSDraggingSource's draggingSession:endedAtPoint:operation:"),
                () -> assertTrue(upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS)), "IUnknown's AddRef"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT)),
                        "IDropSource's QueryContinueDrag"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT)),
                        "IDataObject's SetData"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS)),
                        "IEnumFORMATETC's Next"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS)),
                        "libwayland's wl_dispatcher_func_t"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS)), "Xlib's XErrorHandler"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS)),
                        "Carbon's EventHandlerProcPtr"),
                () -> assertTrue(
                        upcalls.stream()
                                .anyMatch(d -> d.returnLayout()
                                        .filter(StructLayout.class::isInstance)
                                        .isPresent()),
                        "the measure callback returns YGSize by value"),
                () -> assertTrue(upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS)), "the tray's"),
                // The three log hooks. Named rather than counted, because a
                // count that moved is the least informative failure there is:
                // these are the shapes GLib's two log hooks and SDL's one have,
                // and a native image that has not been told about them meets an
                // unregistered stub the first time a tray is created.
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, ADDRESS, ADDRESS)),
                        "GLib's GLogFunc"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS)),
                        "GLib's GLogWriterFunc"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, JAVA_INT, ADDRESS)),
                        "SDL's SDL_LogOutputFunction"),
                // A page calling back into the application: the id,
                // the arguments as JSON, and the number the binding was made
                // with.
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS)),
                        "a web page's binding callback"),
                // A page's cookies arriving, and a page asking whether it may
                // go somewhere: the request number first, then the text.
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(JAVA_LONG, ADDRESS)), "a page's cookie answer"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, ADDRESS)),
                        "a page's navigation decision"),
                // The notification center's delegate methods and its permission
                // answer, a block whose second argument is a BOOL.
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS)),
                        "a notification delegate method"),
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, JAVA_BYTE, ADDRESS)),
                        "the notification permission block"),
                // The Windows notification icon's window procedure: a window, a
                // message, and its two parameters, answered with an LRESULT.
                () -> assertTrue(
                        upcalls.contains(FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG)),
                        "a window procedure"));
    }

    /// Every owner's stub is made over a method looked up by name, and the
    /// image answers that lookup only for a registered method. An owner with no
    /// matching method would mean its target lives somewhere this cannot see.
    @Test
    @DisplayName("finds the method behind every upcall owner's stub")
    void everyOwnerHasATarget() {
        var targets = ForeignSurface.upcallTargets();
        var owners = new TreeSet<String>();
        for (var target : targets) {
            owners.add(target.getDeclaringClass().getName());
        }
        var expected = new TreeSet<String>();
        for (var owner : ForeignSurface.UPCALL_OWNERS) {
            expected.add(owner.getName());
        }
        assertAll(
                () -> assertEquals(expected, owners),
                () -> assertTrue(names(targets, MeasureCallback.class).containsAll(List.of("invoke", "baseline"))),
                () -> assertTrue(names(targets, GlibLog.class).containsAll(List.of("handle", "write")), "GLib's two"),
                () -> assertEquals(List.of("output"), names(targets, SdlLog.class), "SDL's one"),
                () -> assertTrue(names(targets, SdlClipboard.class).containsAll(List.of("forget", "provide"))),
                () -> assertTrue(names(targets, SdlTray.class).contains("invoke"), "bound to its entry first"),
                () -> assertTrue(targets.stream().noneMatch(Method::isSynthetic), "a lambda is never a stub's target"));
    }

    private static List<String> names(List<Method> targets, Class<?> owner) {
        return targets.stream()
                .filter(target -> target.getDeclaringClass() == owner)
                .map(Method::getName)
                .toList();
    }

    @Test
    @DisplayName("takes a method whose leading arguments are bound before the stub is made")
    void boundArguments() throws NoSuchMethodException {
        var shape = MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class);
        var exact = Targets.class.getDeclaredMethod("exact", MemorySegment.class, MemorySegment.class);
        var bound = Targets.class.getDeclaredMethod("bound", int.class, MemorySegment.class, MemorySegment.class);
        var swapped = Targets.class.getDeclaredMethod("swapped", MemorySegment.class, int.class);
        var returns = Targets.class.getDeclaredMethod("returns", MemorySegment.class, MemorySegment.class);
        var nothing = Targets.class.getDeclaredMethod("nothing");
        assertAll(
                () -> assertTrue(ForeignSurface.isTarget(exact, shape)),
                () -> assertTrue(ForeignSurface.isTarget(bound, shape)),
                () -> assertFalse(ForeignSurface.isTarget(swapped, shape)),
                () -> assertFalse(ForeignSurface.isTarget(returns, shape)),
                () -> assertTrue(ForeignSurface.isTarget(nothing, MethodType.methodType(void.class))),
                () -> assertFalse(
                        ForeignSurface.isTarget(bound, MethodType.methodType(void.class)),
                        "an empty shape is not a suffix of everything"));
    }

    /// Methods shaped like stub targets, and like near misses.
    @SuppressWarnings("unused")
    private static final class Targets {
        static void exact(MemorySegment a, MemorySegment b) {}

        static void bound(int index, MemorySegment a, MemorySegment b) {}

        static void swapped(MemorySegment a, int b) {}

        static int returns(MemorySegment a, MemorySegment b) {
            return 0;
        }

        static void nothing() {}
    }

    @Test
    @DisplayName("reads a descriptor's carriers, a struct by value as a segment")
    void carriers() {
        assertAll(
                () -> assertEquals(
                        MethodType.methodType(void.class, MemorySegment.class, int.class),
                        ForeignSurface.carriers(FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT))),
                () -> assertEquals(
                        MethodType.methodType(MemorySegment.class, float.class),
                        ForeignSurface.carriers(FunctionDescriptor.of(Layouts.YG_SIZE.layout(), JAVA_FLOAT))));
    }

    /// The holders that bind a **system** library, which is the case
    /// [#everyHandleIsCovered] cannot see: they keep no `FD_…` handle, because
    /// the library may be absent and the handle is linked only where it is not.
    ///
    /// This is the shape that took the showcase's Linux native image down.
    /// `PortalSettings` binds `dbus_bus_get` and built its
    /// descriptor inside the constructor, so nothing recorded it on a build
    /// machine without libdbus — and the image met it unregistered the first
    /// time a window asked the desktop about reduced motion.
    ///
    /// **Independent of what this machine has installed**, which is the whole
    /// point and is what makes the test worth having: it passes on a machine
    /// with no libdbus, no libobjc and no user32, and it failed before the fix
    /// on every one of them.
    @Test
    @DisplayName("declares the system libraries' shapes, present or not")
    void systemLibraryShapesAreDeclared() {
        var downcalls = ForeignSurface.downcalls();
        assertAll(
                () -> assertTrue(
                        downcalls.contains(FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS)),
                        "libdbus' dbus_bus_get — the one that crashed"),
                () -> assertTrue(
                        downcalls.contains(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS)),
                        "libdbus' dbus_message_iter_init_append"),
                () -> assertTrue(
                        downcalls.contains(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS)),
                        "libdbus' dbus_message_new_method_call"),
                () -> assertTrue(
                        downcalls.contains(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)),
                        "libobjc's objc_msgSend returning a BOOL — macOS' reduce-motion answer"),
                () -> assertTrue(
                        downcalls.contains(FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT)),
                        "user32's SystemParametersInfoW — Windows' reduce-motion answer"));
    }

    /// The rule behind the test above, held to the source so that the next
    /// holder cannot reintroduce the defect.
    ///
    /// A descriptor written inline at a `Bindings.link(…)` call site is one
    /// built when the binding runs, and a binding against a system library runs
    /// only where that library is. Written as a constant it is built when the
    /// class is initialised, which [ForeignSurface] does for every class in a
    /// `…calls` package on any machine at all.
    @Test
    @DisplayName("no system-library descriptor is built at its link site")
    void systemLibraryShapesAreConstants() throws IOException {
        var sources = holderSources();
        var inline = new TreeSet<String>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (var file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                var text = Files.readString(file);
                // `Bindings.link(` followed by anything but a bare identifier
                // and its closing bracket. Whitespace and newlines between the
                // two are spotless' business and not this test's.
                var matcher = LINK_ARGUMENT.matcher(text);
                while (matcher.find()) {
                    if (!matcher.group(1).strip().matches("\\w+")) {
                        inline.add(file.getFileName() + ": " + matcher.group(1).strip());
                    }
                }
            }
        }
        assertEquals(
                new TreeSet<String>(),
                inline,
                "these descriptors are built where they are linked, so a machine without the library"
                        + " never records them — declare each as a constant through Bindings.describe.");
    }

    /// `Bindings.link(` and everything up to its matching close, which for these
    /// three files is always the whole argument: a descriptor, or the name of
    /// one.
    private static final Pattern LINK_ARGUMENT =
            Pattern.compile("Bindings\\.link\\(((?:[^()]|\\([^()]*\\))*)\\)", Pattern.DOTALL);

    /// `native/libgoldberry/src/main/java/.../desktop/calls`, the one package that binds
    /// libraries other than `libgoldberry`.
    private static Path holderSources() {
        var sources = mainSources().resolve("dev/goldberry/natives/desktop/calls");
        assertTrue(Files.isDirectory(sources), sources.toString());
        return sources;
    }

    /// The downcall twin of [#ownersCoverTheSources()], and the reason both
    /// exist: a shape reaches the metadata only if it passes a choke point, so
    /// what has to be guarded is that there are no other doors.
    ///
    /// `Linker.downcallHandle` is called in exactly two places — [Downcalls],
    /// which records, and `Bindings`, whose callers declare their shapes as
    /// constants and are held to it by [#systemLibraryShapesAreConstants()]. A
    /// third would be a binding nothing records, which is the same hole again.
    @Test
    @DisplayName("links a downcall in two places, and both of them record")
    void downcallsHaveTwoChokePoints() throws IOException {
        var sources = mainSources();
        var callers = new TreeSet<String>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (var file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                if (Files.readString(file).contains(".downcallHandle(")) {
                    callers.add(file.getFileName().toString());
                }
            }
        }
        assertEquals(
                new TreeSet<>(List.of("Bindings.java", "Downcalls.java")),
                callers,
                "a downcall linked anywhere else is a shape no metadata knows about — link it through"
                        + " Downcalls or Bindings so the native image is told about it");
    }

    private static Path mainSources() {
        var sources = NativeProject.directory().resolve("src/main/java");
        assertTrue(Files.isDirectory(sources), sources.toString());
        return sources;
    }

    /// The owners are a list, so the list is held to the tree: every class that
    /// makes a stub declares its shape, or the image meets it unregistered.
    @Test
    @DisplayName("names every class that makes an upcall stub")
    void ownersCoverTheSources() throws IOException {
        var sources = mainSources();
        var makers = new TreeSet<String>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (var file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                if (Files.readString(file).contains(".upcallStub(")) {
                    makers.add(binaryName(sources.relativize(file)));
                }
            }
        }
        var owners = new TreeSet<String>();
        for (var owner : ForeignSurface.UPCALL_OWNERS) {
            owners.add(owner.getName());
        }
        assertEquals(makers, owners);
    }

    private static String binaryName(Path relative) {
        var name = new StringBuilder();
        for (var element : relative) {
            if (!name.isEmpty()) {
                name.append('.');
            }
            name.append(element.toString());
        }
        return name.substring(0, name.lastIndexOf("."));
    }

    private static MethodHandle handleOf(Class<?> holder) {
        for (var field : holder.getDeclaredFields()) {
            if (field.getName().startsWith("FD_")
                    && field.getType() == MethodHandle.class
                    && Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                try {
                    return (MethodHandle) field.get(null);
                } catch (IllegalAccessException e) {
                    throw new AssertionError(holder.getName(), e);
                }
            }
        }
        return null;
    }
}
