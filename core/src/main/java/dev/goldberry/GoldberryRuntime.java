package dev.goldberry;

import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.log.Startup;
import dev.goldberry.render.Backend;
import dev.goldberry.render.BackendException;
import dev.goldberry.render.backend.sdl3.Sdl3Backend;
import dev.goldberry.render.event.BackendEvent;
import dev.goldberry.render.event.EventLoop;
import dev.goldberry.render.window.BackendWindow;

/// The backend and event loop, owned so applications do not have to be.
///
/// Created on the first [Window#open], on whichever thread makes that call,
/// which becomes the UI thread for the process. That is the same rule the backend
/// SPI states; the only difference is that nobody has to write it down in their
/// `main`.
///
/// Package-private. [Goldberry] and [Window] are the public surface; this is the
/// wiring behind them.
final class GoldberryRuntime {

    private static final Logger LOG = Logs.of(GoldberryRuntime.class);

    private static @Nullable GoldberryRuntime instance;

    private final Backend backend;
    private final EventLoop loop;
    /// Declared as an `IdentityHashMap` rather than a `Map`, which is the
    /// difference between the identity semantics being a fact about this field
    /// and a fact about one line of its initializer.
    ///
    /// It matters here more than most places: a `BackendWindow` is looked up by
    /// *which window it is*, and an implementation that grew a value-based
    /// `equals` would silently make two windows one entry. Reading the
    /// declaration now tells you that cannot happen.
    private final IdentityHashMap<BackendWindow, Window> windows = new IdentityHashMap<>();

    /// Told after **any** window's focus changed — see [#onFocusChange].
    private @Nullable Runnable focusWatcher;

    /// Watches every window's focus, for the one consumer that needs the set
    /// rather than the event.
    ///
    /// A popup is dismissed when the *application* loses focus, and no platform
    /// reports that: it reports each window's, and focus moving from one of the
    /// application's windows to another is a lost and a gained. Only something
    /// that can see every window can tell that from leaving, and that is the
    /// launcher.
    /// Told what the system asked the application to open: a URL or a file's
    /// path, from a [BackendEvent.OpenUrl].
    private @Nullable Consumer<String> openUrlWatcher;

    /// Sets what hears [BackendEvent.OpenUrl]: the launcher, which hands it to
    /// the application. One, for [#onFocusChange]'s reason.
    void onOpenUrl(Consumer<String> watcher) {
        this.openUrlWatcher = watcher;
    }

    void onFocusChange(Runnable watcher) {
        this.focusWatcher = watcher;
    }

    /// Whether any window of this application has the keyboard.
    boolean anyWindowFocused() {
        for (var window : windows.values()) {
            if (window.isFocused()) {
                return true;
            }
        }
        return false;
    }

    private GoldberryRuntime(Backend backend) {
        this(backend, new EventLoop(backend));
    }

    /// With a loop somebody else made: a test's, over a clock it moves.
    private GoldberryRuntime(Backend backend, EventLoop loop) {
        this.backend = backend;
        this.loop = loop;
    }

    /// The runtime, starting the desktop backend on first use.
    static synchronized GoldberryRuntime get() {
        if (instance == null) {
            LOG.debug(
                    "starting the Goldberry runtime on {}",
                    Thread.currentThread().getName());
            Startup.mark("runtime starting");
            Startup.logModules();
            instance = new GoldberryRuntime(Startup.time("backend ready", Sdl3Backend::new));
            Startup.mark("event loop ready");
        }
        return instance;
    }

    /// Installs a backend before anything starts one.
    ///
    /// How tests run the whole front door against `headless`, with no display and
    /// no native library. Not public: an application choosing its own backend is
    /// a real use case, but not one with a caller yet, and a setter that must be
    /// called before an implicit initialization is a bad shape to publish.
    static synchronized void install(Backend backend) {
        install(backend, new EventLoop(Objects.requireNonNull(backend, "backend")));
    }

    /// Installs a backend and the loop over it, before anything starts one.
    ///
    /// For a test that drives the loop's clock: `TestClock.loopOver(backend)`
    /// makes a loop whose delays elapse when the test says so, and a tooltip's
    /// dwell or a menu's safe triangle is then asserted at an exact time rather
    /// than slept past. The loop must be over `backend`, since it is the one the
    /// runtime pumps.
    static synchronized void install(Backend backend, EventLoop loop) {
        if (instance != null) {
            throw new IllegalStateException("the Goldberry runtime is already started");
        }
        instance =
                new GoldberryRuntime(Objects.requireNonNull(backend, "backend"), Objects.requireNonNull(loop, "loop"));
    }

    /// Whether a runtime exists yet. Lets [Goldberry#run()] refuse politely
    /// rather than starting a backend nobody asked for.
    static synchronized boolean isStarted() {
        return instance != null;
    }

    static synchronized void shutdown() {
        if (instance != null) {
            shutdown(instance);
        }
    }

    /// Shuts `runtime` down if it is still the current one.
    ///
    /// For [Goldberry#run()], whose loop may have been outlived: a handler that
    /// called [Goldberry#shutdown()] and then opened a window started a second
    /// runtime, and that one is not this loop's to close.
    static synchronized void shutdown(GoldberryRuntime runtime) {
        if (instance != runtime) {
            return;
        }
        runtime.loop.ui().requireUiThread();
        instance = null;
        LOG.debug("shutting the Goldberry runtime down");
        runtime.loop.close();
        runtime.backend.close();
        runtime.windows.clear();
    }

    Backend backend() {
        return backend;
    }

    EventLoop loop() {
        return loop;
    }

    /// The drag out in flight, or null. One at a time: the platform has one
    /// pointer, and a second hand-off while one is out is refused.
    private @Nullable DragFlight flight;

    @Nullable
    DragFlight flight() {
        return flight;
    }

    void flightStarted(DragFlight value) {
        flight = Objects.requireNonNull(value, "value");
    }

    void flightEnded(DragFlight value) {
        if (flight == value) {
            flight = null;
        }
    }

    /// The window wrapping `backendWindow`, or null when it is none of this
    /// application's, or has closed.
    @Nullable
    Window windowFor(BackendWindow backendWindow) {
        return windows.get(backendWindow);
    }

    void register(BackendWindow backendWindow, Window window) {
        windows.put(backendWindow, window);
    }

    void forget(BackendWindow backendWindow) {
        windows.remove(backendWindow);
    }

    /// Runs until every window has closed.
    void run() {
        loop.requireNotRunning();
        loop.run(this::dispatch);
    }

    /// Routes one backend event to the window it belongs to.
    ///
    /// The exhaustive switch is the reason [BackendEvent] is sealed: when pointer
    /// and keyboard events arrive, this stops compiling until it says what it
    /// does with them.
    private void dispatch(BackendEvent event) {
        // The application's, not a window's: heard before the window lookup,
        // which an event naming a window that has closed would not get past.
        if (event instanceof BackendEvent.OpenUrl open) {
            var watcher = openUrlWatcher;
            if (watcher != null) {
                watcher.accept(open.target());
            }
            return;
        }
        var window = windows.get(event.window());
        if (window == null) {
            // An event for a window already closed on the Java side. The backend
            // had not caught up; there is nothing left to tell.
            return;
        }
        // A window under a modal one of its own takes no input until that
        // closes, whatever the platform does about it.
        if (window.swallowedWhileBlocked(event)) {
            return;
        }
        route(window, event);
    }

    /// Hands one event to the window it names.
    private void route(Window window, BackendEvent event) {
        switch (event) {
            case BackendEvent.FrameDue _ -> window.paint();
            case BackendEvent.Exposed _ -> window.repaint();
            case BackendEvent.Resized resized -> window.handleResize(resized.size());
            case BackendEvent.Moved moved -> window.handleMoved(moved.position());
            case BackendEvent.ScaleChanged rescaled -> window.handleScaleChange(rescaled.scale());
            case BackendEvent.CloseRequested _ -> window.handleCloseRequest();
            case BackendEvent.PointerMoved moved -> window.handlePointerMoved(moved.x(), moved.y(), moved.modifiers());
            case BackendEvent.PointerPressed pressed ->
                window.handlePointerPressed(
                        pressed.x(), pressed.y(), pressed.button(), pressed.clickCount(), pressed.modifiers());
            case BackendEvent.PointerReleased released ->
                window.handlePointerReleased(
                        released.x(), released.y(), released.button(), released.clickCount(), released.modifiers());
            case BackendEvent.PointerWheel wheel ->
                window.handlePointerWheel(
                        wheel.x(),
                        wheel.y(),
                        wheel.deltaX(),
                        wheel.deltaY(),
                        wheel.ticksX(),
                        wheel.ticksY(),
                        wheel.modifiers());
            case BackendEvent.PointerPinch pinch ->
                window.handlePointerPinch(pinch.phase(), pinch.scale(), pinch.modifiers());
            case BackendEvent.PointerExited _ -> window.handlePointerExited();
            case BackendEvent.FocusChanged focus -> {
                window.handleFocusChanged(focus.focused());
                // Told after the flag is set, so a watcher asking "is anything of
                // ours focused" reads the answer this event produced rather than
                // the one before it.
                if (focusWatcher != null) {
                    focusWatcher.run();
                }
            }
            case BackendEvent.OcclusionChanged occlusion -> window.handleOcclusionChanged(occlusion.occluded());
            case BackendEvent.MaximizedChanged maximized -> window.handleMaximizedChanged(maximized.maximized());
            case BackendEvent.FullscreenChanged full -> window.handleFullscreenChanged(full.fullscreen());
            case BackendEvent.SystemThemeChanged themed -> window.handleSystemThemeChanged(themed.theme());
            case BackendEvent.KeyPressed key -> window.handleKeyPressed(key.keycode(), key.modifiers(), key.repeat());
            case BackendEvent.KeyReleased key -> window.handleKeyReleased(key.keycode(), key.modifiers());
            case BackendEvent.TextInput text -> window.handleTextInput(text.text());
            case BackendEvent.TextEditing preedit ->
                window.handlePreedit(preedit.text(), preedit.start(), preedit.length());
            case BackendEvent.FileDropped dropped -> window.handleFileDropped(dropped.path(), dropped.x(), dropped.y());
            case BackendEvent.TextDropped dropped -> window.handleTextDropped(dropped.text(), dropped.x(), dropped.y());
            case BackendEvent.FileDropCompleted done -> window.handleDropCompleted(done.x(), done.y());
            case BackendEvent.OpenUrl _ -> {
                // The application's: dispatch hands it over before it looks a
                // window up, so it never reaches a window.
            }
        }
    }

    static BackendException notStarted() {
        return new BackendException(
                "no window has been opened, so there is nothing to run." + " Call Window.open(...) first.");
    }
}
