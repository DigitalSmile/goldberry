package dev.goldberry.natives.metadata;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import dev.goldberry.natives.Downcalls;
import dev.goldberry.natives.Upcalls;
import dev.goldberry.natives.desktop.dragout.cocoa.CocoaDraggingSource;
import dev.goldberry.natives.desktop.dragout.ole.OleDataObject;
import dev.goldberry.natives.desktop.dragout.ole.OleDropSource;
import dev.goldberry.natives.desktop.dragout.ole.OleFormatEnumerator;
import dev.goldberry.natives.desktop.dragout.x11.X11EventHook;
import dev.goldberry.natives.desktop.dragout.x11.XlibXdnd;
import dev.goldberry.natives.desktop.macos.MacMenuBar;
import dev.goldberry.natives.desktop.macos.MacNotifier;
import dev.goldberry.natives.desktop.notify.WindowsNotifier;
import dev.goldberry.natives.desktop.shortcuts.CarbonHotkeys;
import dev.goldberry.natives.desktop.shortcuts.XlibHotkeys;
import dev.goldberry.natives.desktop.windows.ComServer;
import dev.goldberry.natives.glib.GlibLog;
import dev.goldberry.natives.sdl.SdlEventWatch;
import dev.goldberry.natives.sdl.SdlFileDialogs;
import dev.goldberry.natives.sdl.SdlLog;
import dev.goldberry.natives.sdl.desktop.SdlClipboard;
import dev.goldberry.natives.sdl.desktop.SdlTray;
import dev.goldberry.natives.wayland.WaylandDispatcher;
import dev.goldberry.natives.webview.Webview;
import dev.goldberry.natives.yoga.MeasureCallback;

/// Every foreign signature this module can cross, found from the classes rather
/// than from a run.
///
/// A holder links its `FD_…` handle in its class initialiser, so initialising
/// every class in the `…calls` packages is what fills [Downcalls#linked()]; the
/// classes are found by listing the module, so a holder added tomorrow is
/// counted tomorrow. The upcall owners are a list, because an upcall's
/// descriptor lives beside the stub that uses it, and a test holds the list to
/// the source tree.
///
/// Initialising a holder needs no `libgoldberry`: an unbound handle is linked
/// from a descriptor and names no address, which is the whole reason a holder is
/// shaped as it is.
///
/// Read more:
/// [Two metadata directories](https://goldberry.dev/docs/native.html#two-metadata-directories-traced-and-written).
public final class ForeignSurface {

    /// The packages that hold nothing but holders, which is what lets them be
    /// initialised wholesale here and at image build time alike.
    static final String HOLDER_PACKAGE_SUFFIX = ".calls";

    /// The classes that make an upcall stub, each declaring its shape through
    /// [Upcalls#describe] in a static initialiser.
    static final List<Class<?>> UPCALL_OWNERS = List.of(
            SdlEventWatch.class,
            X11EventHook.class,
            SdlFileDialogs.class,
            SdlTray.class,
            MeasureCallback.class,
            SdlClipboard.class,
            // The two log bridges. `GlibLog` declares two shapes
            // rather than one -- a `GLogFunc` and a `GLogWriterFunc` -- which is
            // the first owner here to do so, and the reason `describe` is a call
            // rather than a field.
            SdlLog.class,
            GlibLog.class,
            // A page's own script calling back. One stub for every
            // binding of every page, so the owner is the wrapper rather than
            // anything per-page.
            Webview.class,
            // The macOS menu bar's one action and the notification center's
            // delegate: classes of this process's own whose methods are stubs.
            MacMenuBar.class,
            MacNotifier.class,
            // The window procedure of the Windows notification icon's own
            // message-only window, which hears a click on the balloon.
            WindowsNotifier.class,
            // The X error handler a global shortcut's grab is made under, and
            // the Carbon event handler that hears a macOS hotkey.
            XlibHotkeys.class,
            CarbonHotkeys.class,
            // The X error handler a drag out speaks XDND under.
            XlibXdnd.class,
            // Every Wayland event of every proxy a drag out makes, through
            // `wl_proxy_add_dispatcher`: one shape for all of Wayland.
            WaylandDispatcher.class,
            // The COM objects a Windows drag out hands `DoDragDrop`: IUnknown's
            // three methods, shared, then each interface's own.
            ComServer.class,
            OleDataObject.class,
            OleFormatEnumerator.class,
            OleDropSource.class,
            // A macOS drag out's source object: the dragging source and the
            // pasteboard item's data provider, two of its methods taking an
            // NSPoint by value.
            CocoaDraggingSource.class);

    /// The classes that bind a system library outside a `…calls` package —
    /// libdbus, libobjc, shell32, ole32, advapi32, kernel32, gdi32, Security,
    /// libX11, libc, Carbon — and declare every shape they send as a constant, so that
    /// initialising them records the shapes wherever the library is missing.
    /// Their libraries are opened by nested holders, which this does not
    /// touch.
    static final List<String> SYSTEM_LIBRARY_SHAPES = List.of(
            "dev.goldberry.natives.desktop.dbus.Dbus",
            "dev.goldberry.natives.desktop.notify.WindowsNotifier",
            "dev.goldberry.natives.desktop.notify.WindowsTaskbar",
            "dev.goldberry.natives.desktop.windows.Com",
            "dev.goldberry.natives.desktop.keychain.MacKeychain",
            "dev.goldberry.natives.desktop.keychain.WindowsCredentials",
            "dev.goldberry.natives.desktop.macos.ObjC",
            "dev.goldberry.natives.x11.XlibVisuals",
            "dev.goldberry.natives.x11.XlibCompositing",
            "dev.goldberry.natives.x11.XcursorSize",
            "dev.goldberry.natives.x11.XlibMutterHints",
            "dev.goldberry.natives.desktop.shortcuts.PollWakeup",
            "dev.goldberry.natives.desktop.shortcuts.XlibHotkeys",
            "dev.goldberry.natives.desktop.shortcuts.WindowsHotkeys",
            "dev.goldberry.natives.desktop.shortcuts.CarbonHotkeys",
            XlibXdnd.class.getName(),
            "dev.goldberry.natives.desktop.windows.Win32GlobalMemory",
            "dev.goldberry.natives.desktop.dragout.ole.OleCalls",
            "dev.goldberry.natives.desktop.dragout.ole.OleDataObject",
            "dev.goldberry.natives.desktop.dragout.ole.OleDragImage",
            "dev.goldberry.natives.desktop.dragout.cocoa.CocoaDragItems",
            "dev.goldberry.natives.wayland.WaylandClient",
            "dev.goldberry.natives.wayland.Descriptors");

    private ForeignSurface() {}

    /// Every downcall descriptor, after initialising every holder.
    public static List<FunctionDescriptor> downcalls() {
        for (var name : holderClassNames()) {
            initialise(name);
        }
        for (var name : SYSTEM_LIBRARY_SHAPES) {
            initialise(name);
        }
        return Downcalls.linked();
    }

    /// Every upcall descriptor, after initialising every owner.
    public static List<FunctionDescriptor> upcalls() {
        for (var owner : UPCALL_OWNERS) {
            initialise(owner.getName());
        }
        return Upcalls.declared();
    }

    /// The methods the upcall stubs are made over: every method an owner declares
    /// whose Java signature ends in the carriers of a declared upcall shape,
    /// sorted by owner, name and parameters.
    ///
    /// "Ends in", because a target may take more than the shape passes: a tray
    /// entry's `invoke` takes the entry's index first, and `insertArguments`
    /// binds it before the stub is made, the way `bindTo` binds a receiver.
    ///
    /// A stub's target is found by name through `MethodHandles.Lookup`, and a
    /// native image answers that only for a method it was told about. The
    /// foreign registration covers the stub and not the lookup, so without these
    /// the image fails one step earlier, with no handle to bind. Matching on the
    /// signature, rather than listing names, is what keeps an owner added
    /// tomorrow registered tomorrow. A method that matches and is never a target
    /// costs one reflective registration and nothing else.
    public static List<Method> upcallTargets() {
        var shapes = upcalls().stream().map(ForeignSurface::carriers).toList();
        return UPCALL_OWNERS.stream()
                .flatMap(owner -> Arrays.stream(owner.getDeclaredMethods()))
                .filter(method -> !method.isSynthetic())
                .filter(method -> shapes.stream().anyMatch(shape -> isTarget(method, shape)))
                .sorted(Comparator.comparing(
                                (Method method) -> method.getDeclaringClass().getName())
                        .thenComparing(Method::getName)
                        .thenComparing(method -> Arrays.toString(method.getParameterTypes())))
                .toList();
    }

    /// Whether a stub of `shape` can be made over `method`, once its leading
    /// arguments are bound. A shape that takes nothing matches only a method
    /// that takes nothing, or every method of the right return would be one.
    static boolean isTarget(Method method, MethodType shape) {
        var parameters = List.of(method.getParameterTypes());
        var passed = shape.parameterList();
        var bound = parameters.size() - passed.size();
        return method.getReturnType() == shape.returnType()
                && bound >= 0
                && (bound == 0 || !passed.isEmpty())
                && parameters.subList(bound, parameters.size()).equals(passed);
    }

    /// The Java signature a stub's target has for `descriptor`: every scalar is
    /// its carrier, and every address or struct by value a `MemorySegment`.
    static MethodType carriers(FunctionDescriptor descriptor) {
        var returned = descriptor.returnLayout().map(ForeignSurface::carrier).orElse(void.class);
        var parameters = descriptor.argumentLayouts().stream()
                .<Class<?>>map(ForeignSurface::carrier)
                .toList();
        return MethodType.methodType(returned, parameters);
    }

    private static Class<?> carrier(MemoryLayout layout) {
        return layout instanceof ValueLayout value ? value.carrier() : MemorySegment.class;
    }

    /// The binary names of every class in a `…calls` package of this module,
    /// nested holders included, sorted.
    static List<String> holderClassNames() {
        try (Stream<String> resources = resourceNames()) {
            return resources
                    .filter(name -> name.endsWith(".class"))
                    .map(name ->
                            name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                    .filter(ForeignSurface::inHolderPackage)
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean inHolderPackage(String binaryName) {
        var dot = binaryName.lastIndexOf('.');
        return dot > 0 && binaryName.substring(0, dot).endsWith(HOLDER_PACKAGE_SUFFIX);
    }

    /// The resource names of this module: through its reader when it is a named
    /// module, else by walking the code source, which is a directory under
    /// Gradle and a jar everywhere else.
    private static Stream<String> resourceNames() throws IOException {
        var module = ForeignSurface.class.getModule();
        if (module.isNamed() && module.getLayer() != null) {
            var reference = module.getLayer()
                    .configuration()
                    .findModule(module.getName())
                    .orElseThrow()
                    .reference();
            var reader = reference.open();
            return reader.list().onClose(() -> close(reader));
        }
        Path location;
        try {
            location = Path.of(ForeignSurface.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI());
        } catch (URISyntaxException e) {
            throw new IOException("the code source of " + ForeignSurface.class.getName() + " is not a file", e);
        }
        if (Files.isDirectory(location)) {
            return relativeNames(location, location);
        }
        var jar = FileSystems.newFileSystem(location);
        var root = jar.getPath("/");
        return relativeNames(root, root).onClose(() -> close(jar));
    }

    private static Stream<String> relativeNames(Path root, Path start) throws IOException {
        return Files.walk(start)
                .filter(Files::isRegularFile)
                .map(file -> root.relativize(file).toString().replace(java.io.File.separatorChar, '/'));
    }

    private static void close(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void initialise(String binaryName) {
        try {
            Class.forName(binaryName, true, ForeignSurface.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("listed by the module and not loadable: " + binaryName, e);
        }
    }
}
