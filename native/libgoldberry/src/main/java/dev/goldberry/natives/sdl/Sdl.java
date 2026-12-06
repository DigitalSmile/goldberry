package dev.goldberry.natives.sdl;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.NativePlatform;
import dev.goldberry.natives.sdl.calls.SdlCoreCalls;

/// Process-wide SDL3 lifecycle, subsystem settings and error reporting.
///
/// [#get()] loads the bindings on first use. [#version()] can report the linked
/// SDL version before the video subsystem opens. [SdlVideo] handles windows,
/// events and presentation once the backend initializes video.
///
/// Two SDL conventions are translated at this boundary rather than passed on:
///
/// **`bool` plus `SDL_GetError()` becomes [SdlException].** SDL returns `false`
/// and leaves a message that the next failing call on the same thread will
/// overwrite. Checking every return value by hand is how that message gets lost.
///
/// **`SDL_InitFlags` becomes a [Set] of [SdlSubsystem].** A bit mask is
/// error-prone in a language with enums and sets.
///
/// The backend owns initialization and shutdown. [#quit()] shuts down every
/// subsystem for the process, including any initialized by another caller.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public final class Sdl {

    /// The SDL these bindings were written against, and the floor the pinned ref
    /// in `gradle/libs.versions.toml` must meet. Before 3.2.0 the lifecycle calls
    /// returned `int` rather than `bool`, so on an older SDL the descriptors here
    /// are the wrong width — which reads as a working binding that returns
    /// nonsense, not as a link error.
    public static final SdlVersion MINIMUM_VERSION = new SdlVersion(3, 2, 0);

    private static final class Holder {
        private static final Sdl INSTANCE = new Sdl(NativeLibrary.get().lookup());
    }

    private final SdlCoreCalls sdlCoreCalls;

    private Sdl(SymbolLookup lookup) {
        this.sdlCoreCalls = SdlCoreCalls.bind(lookup);
        // Set once, at the normal priority: an application's own setHint later,
        // or the environment variable of the same name, still decides.
        defaultCameraDrivers().ifPresent(order -> setHint(CAMERA_DRIVER_HINT, order));
    }

    /// The SDL bindings, loading `libgoldberry` on first call.
    public static Sdl get() {
        return Holder.INSTANCE;
    }

    /// The version of SDL linked into this library.
    ///
    /// Static linking makes this a build fact rather than a runtime one, which is
    /// the point: there is no system SDL to disagree with.
    public SdlVersion version() {
        return SdlVersion.decode(sdlCoreCalls.getVersion().call());
    }

    /// SDL's source revision string. Empty when SDL was built from a tarball
    /// rather than a checkout.
    public String revision() {
        return readString(sdlCoreCalls.getRevision().call());
    }

    /// The hint naming the video driver to use — `SDL_VIDEO_DRIVER`.
    ///
    /// Must be set before video is initialized.
    public static final String VIDEO_DRIVER_HINT = "SDL_VIDEO_DRIVER";

    /// The hint deciding whether a renderer's `present` waits for vertical blank
    /// — `SDL_RENDER_VSYNC`.
    ///
    /// Goldberry creates no renderer, so this looks like it should not matter.
    /// It does: on a platform whose SDL video driver implements no window
    /// surface — Wayland is one — `SDL_GetWindowSurface` falls back to a hidden
    /// `SDL_Renderer`, and every `SDL_UpdateWindowSurfaceRects` ends in that
    /// renderer's `SDL_RenderPresent`. This is the only channel that
    /// reaches it.
    ///
    /// Must be set before the surface is first acquired, which is when SDL
    /// builds the renderer.
    public static final String RENDER_VSYNC_HINT = "SDL_RENDER_VSYNC";

    /// The hint deciding whether a window surface is SDL's own renderer or the
    /// video driver's framebuffer: `SDL_FRAMEBUFFER_ACCELERATION`, `0` for
    /// the driver's.
    ///
    /// **On X11 the renderer costs the window its identity.** It is OpenGL
    /// first, and a window a Vulkan swapchain was released from has lost its
    /// OpenGL flag, so building the renderer reconfigures the window. X11 has
    /// no way to do that in place, so SDL destroys the X window and makes a
    /// new one, with a new id. Whatever was parented into the old one goes
    /// with it: an embedded page, which is how it was found.
    ///
    /// Read once per video initialisation, when the first surface is made.
    public static final String FRAMEBUFFER_ACCELERATION_HINT = "SDL_FRAMEBUFFER_ACCELERATION";

    /// The hint naming the X11 visual the next window is created with:
    /// `SDL_VIDEO_X11_WINDOW_VISUALID`, a visual id, read with `strtol` so `0x`
    /// means hexadecimal.
    ///
    /// The only way to give a window that is not an OpenGL one an alpha
    /// channel on X11, which is what a popup with rounded corners needs. Read
    /// when a window is created, so it is set around one creation and cleared
    /// after it.
    public static final String X11_WINDOW_VISUALID_HINT = "SDL_VIDEO_X11_WINDOW_VISUALID";

    /// The hint naming the camera drivers SDL tries, in order:
    /// `SDL_CAMERA_DRIVER`, a comma list. The first that starts is used,
    /// whether or not it lists a camera.
    public static final String CAMERA_DRIVER_HINT = "SDL_CAMERA_DRIVER";

    /// The camera drivers the toolkit has SDL try on this platform, set when
    /// the library is first loaded; empty where SDL's own order is kept.
    public static Optional<String> defaultCameraDrivers() {
        return cameraDrivers(NativePlatform.current().os());
    }

    /// The same, on `os`.
    ///
    /// On Linux PipeWire first, then V4L2. SDL's own order is the other way
    /// round, and V4L2 starts wherever the kernel has video nodes, so PipeWire
    /// would never be asked, and a camera only PipeWire serves (a laptop's
    /// MIPI camera behind libcamera) would never be listed. Where no PipeWire
    /// daemon runs, its driver does not start and V4L2 does.
    static Optional<String> cameraDrivers(NativePlatform.OperatingSystem os) {
        return switch (os) {
            case LINUX -> Optional.of("pipewire,v4l2");
            case MACOS, WINDOWS -> Optional.empty();
        };
    }

    /// Sets an SDL hint.
    ///
    /// Hints are SDL's configuration channel; most must be set before the
    /// subsystem they affect is initialized.
    ///
    /// @return whether SDL accepted it
    public boolean setHint(String name, String value) {
        try (var arena = Arena.ofConfined()) {
            return sdlCoreCalls.setHint().call(arena.allocateFrom(name), arena.allocateFrom(value));
        }
    }

    /// Hands a URL to the desktop's own handler for its scheme.
    ///
    /// `https:` opens the browser, `mailto:` the mail client, `file:` the file
    /// manager — whatever the desktop has registered. Asynchronous on every
    /// platform: SDL returns once the request is made, not once the browser is
    /// up.
    ///
    /// @return whether the request was made; false on a library built before
    ///         the export, or a desktop with no handler for the scheme
    public boolean openUrl(String url) {
        if (!canOpenUrl()) {
            return false;
        }
        var open = sdlCoreCalls.openUrl();
        try (var arena = Arena.ofConfined()) {
            return open.call(arena.allocateFrom(url));
        }
    }

    /// Whether this build of the library exports `SDL_OpenURL` at all — false
    /// on one built before the export was added, which [#openUrl] answers false
    /// for too.
    public boolean canOpenUrl() {
        return sdlCoreCalls.openUrl().isAvailable();
    }

    /// The video driver SDL chose — `wayland`, `x11`, `windows`, `cocoa`.
    ///
    /// Worth logging at startup, and worth checking before believing anything
    /// about windowing behaviour: a Wayland session running an application
    /// through XWayland behaves like X11, including its resize characteristics,
    /// and nothing else in the process gives that away.
    ///
    /// Empty until video is initialized.
    public String videoDriver() {
        return readString(sdlCoreCalls.getCurrentVideoDriver().call());
    }

    /// The modifier keys held **right now**, as SDL's `SDL_Keymod` bitmask.
    ///
    /// Polled rather than carried on the event, because SDL's mouse events do not
    /// carry one -- `SDL_MouseMotionEvent` has no `mod` field where
    /// `SDL_KeyboardEvent` does. Read at the moment an event is translated, which
    /// is inside the same pump that produced it.
    ///
    /// The alternative was latching the modifiers from the last key event, which
    /// needs no new symbol and is wrong in a way that lasts: a window that loses
    /// focus while Shift is held never sees the key release, so the flag stays
    /// down until the next time Shift is pressed and let go.
    ///
    /// Widened to an int here, because the mask is unsigned and Java's short is
    /// not -- SDL's `SDL_KMOD_*` bits stop at 0x4000, but sign extension would
    /// still be a bug waiting for the day one is added above it.
    /// `SDL_Keymod` is a `Uint16`, not an int — SDL's own typedef is what says
    /// so, and binding it as `JAVA_INT` would read two bytes of whatever follows
    /// it in the return register. There is no scalar row for it: the layout
    /// table carries the widths of C's own types, and `Uint16` is SDL's name for
    /// `short`, which is on the table and is what the descriptor uses.
    public int modifierState() {
        return sdlCoreCalls.getModState().call() & 0xFFFF;
    }

    /// Where the pointer is on the **desktop**, in logical points.
    ///
    /// Polled for [#modifierState()]'s reason — read at the moment an event is
    /// translated, inside the pump that produced it — and used for one thing: a
    /// pointer event whose window and whose coordinates disagree about which
    /// space they are in. That happens to every popup on macOS,
    /// and a desktop position plus a window's own position is the one reading
    /// that does not depend on the platform's attribution.
    ///
    /// Two floats out of a confined arena per call. That is a real allocation on
    /// a path that runs per event, and it is bounded by being asked for only when
    /// a popup's coordinates have already failed their bounds check.
    ///
    /// @return the pointer's desktop position
    public float[] globalPointer() {
        try (var arena = Arena.ofConfined()) {
            var x = arena.allocate(ValueLayout.JAVA_FLOAT);
            var y = arena.allocate(ValueLayout.JAVA_FLOAT);
            sdlCoreCalls.getGlobalMouseState().call(x, y);
            return new float[] {x.get(ValueLayout.JAVA_FLOAT, 0), y.get(ValueLayout.JAVA_FLOAT, 0)};
        }
    }

    /// Initializes SDL. Lifecycle calls share a monitor because SDL's subsystem
    /// references are process-wide.
    ///
    /// @throws SdlException if SDL refuses
    public synchronized void initialize(Collection<SdlSubsystem> subsystems) {
        if (!sdlCoreCalls.init().call(SdlSubsystem.mask(subsystems))) {
            throw new SdlException("SDL_Init", lastError());
        }
    }

    /// Initializes further subsystems on top of an existing [#initialize].
    ///
    /// @throws SdlException if SDL refuses
    public synchronized void initializeSubsystems(Collection<SdlSubsystem> subsystems) {
        if (!sdlCoreCalls.initSubSystem().call(SdlSubsystem.mask(subsystems))) {
            throw new SdlException("SDL_InitSubSystem", lastError());
        }
    }

    /// Shuts specific subsystems down. Cannot fail, by SDL's design.
    public synchronized void quitSubsystems(Collection<SdlSubsystem> subsystems) {
        sdlCoreCalls.quitSubSystem().call(SdlSubsystem.mask(subsystems));
    }

    /// Which subsystems are currently initialized.
    ///
    /// Usually a superset of what was requested, because SDL initializes implied
    /// subsystems too — video brings events with it.
    public synchronized Set<SdlSubsystem> wasInit() {
        return SdlSubsystem.decode(sdlCoreCalls.wasInit().call(0));
    }

    /// Shuts SDL down entirely. Process-global: this undoes every initialization,
    /// not only the caller's.
    public synchronized void quit() {
        sdlCoreCalls.quit().call();
    }

    /// The current thread's SDL error, empty when there is none.
    ///
    /// Rarely useful directly — a failing call raises [SdlException] with this
    /// message already attached.
    public String lastError() {
        return readString(sdlCoreCalls.getError().call());
    }

    /// Clears the current thread's SDL error.
    public void clearError() {
        sdlCoreCalls.clearError().call();
    }

    /// SDL's strings are NUL-terminated and owned by SDL. The returned pointer is
    /// zero-length, so it has to be resized before it can be read.
    // Restricted: same reason as LayoutProbe.readString -- a bounded window is
    // what stops a corrupt pointer from becoming an unbounded read. SDL's error
    // and revision strings are short by construction.
    @SuppressWarnings("restricted")
    static String readString(MemorySegment pointer) {
        if (MemorySegment.NULL.equals(pointer)) {
            return "";
        }
        return pointer.reinterpret(MAX_STRING_LENGTH).getString(0);
    }

    /// Bound on strings read back from SDL.
    private static final long MAX_STRING_LENGTH = 4096;
}
