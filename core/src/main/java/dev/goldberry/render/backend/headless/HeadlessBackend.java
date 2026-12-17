package dev.goldberry.render.backend.headless;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.render.Backend;
import dev.goldberry.render.BackendException;
import dev.goldberry.render.backend.sdl3.Sdl3Backend;
import dev.goldberry.render.clipboard.PrimarySelection;
import dev.goldberry.render.composite.Compositor;
import dev.goldberry.render.cursor.CursorPictures;
import dev.goldberry.render.desktop.DisplayPreferences;
import dev.goldberry.render.desktop.PowerState;
import dev.goldberry.render.desktop.SystemTheme;
import dev.goldberry.render.display.Display;
import dev.goldberry.render.event.BackendEvent;
import dev.goldberry.render.event.EventSink;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.popup.BackendPopup;
import dev.goldberry.render.popup.PopupSpec;
import dev.goldberry.render.tray.BackendTray;
import dev.goldberry.render.tray.TraySpec;
import dev.goldberry.render.window.BackendWindow;
import dev.goldberry.render.window.WindowSpec;

/// A backend with no platform underneath it.
///
/// Serves two purposes. It is the target for golden-image tests, which run
/// identically on all three OSes because nothing platform-specific participates.
/// And it is how the SPI itself is testable before
/// any real backend exists: every rule the interfaces state — UI-thread
/// confinement, frame coalescing, damage bounds, buffer size agreement — is
/// enforced here and asserted against.
///
/// Frames are kept rather than drawn. [HeadlessWindow#lastFrame()] is what a test
/// asserts on.
///
/// Events are injected, not observed: [#post] queues one for the next
/// [#pumpEvents]. A test drives the same code path a real backend drives.
///
/// Read more: [Architecture](https://goldberry.dev/docs/overview/architecture.html#the-backend-spi).
public final class HeadlessBackend implements Backend {

    private static final Logger LOG = Logs.of(HeadlessBackend.class);

    /// The scale new windows get. Deliberately fractional in tests elsewhere:
    /// 100% is the scale at which every HiDPI bug hides.
    private final DisplayScale scale;

    /// The UI thread. Captured at construction rather than configured, which is
    /// what makes "the thread that created the backend" checkable instead of
    /// merely documented.
    private final Thread uiThread;

    private final List<HeadlessWindow> windows = new ArrayList<>();

    /// What the next pump will deliver. A deque rather than a queue because a
    /// sink that throws puts the rest of its batch back at the **front** —
    /// see [#requeue].
    private final Deque<BackendEvent> pending = new ArrayDeque<>();

    /// Set by [#wakeup()], which is the one thing another thread may call, so it
    /// is the one piece of state that has to be safe to touch from anywhere.
    private final AtomicBoolean woken = new AtomicBoolean();

    /// The session's clipboard, in memory — lazy and able to refuse.
    ///
    /// Its own class rather than an anonymous one here, because it has state and
    /// two seams a test reaches for; see [HeadlessClipboard] for what it models
    /// and why a headless session has a real clipboard at all.
    private final HeadlessClipboard clipboard = new HeadlessClipboard(this);

    private boolean closed;

    public HeadlessBackend() {
        this(DisplayScale.ONE);
    }

    public HeadlessBackend(DisplayScale scale) {
        this.scale = Objects.requireNonNull(scale, "scale");
        this.uiThread = Thread.currentThread();
    }

    @Override
    public String name() {
        return "headless";
    }

    @Override
    public BackendWindow createWindow(WindowSpec spec) {
        requireUiThread();
        requireOpen();
        Objects.requireNonNull(spec, "spec");

        var window = new HeadlessWindow(this, spec, scale);
        windows.add(window);
        LOG.debug("created headless window \"{}\" {} at {}", spec.title(), spec.size(), scale);
        return window;
    }

    private final HeadlessFileDialogs fileDialogs = new HeadlessFileDialogs();

    /// The desktop this backend pretends to have — what
    /// [BackendWindow#workArea()]
    /// answers with.
    ///
    /// A placement policy is only interesting near an edge, and "near an edge"
    /// needs an edge. 1920×1080 with 40 logical pixels reserved at the bottom:
    /// the reservation is there so that a test which confuses the work area with
    /// the display's full size fails, which is the mistake the two rectangles
    /// exist to tell apart.
    private LogicalRect workArea = LogicalRect.of(0, 0, 1920, 1040);

    /// The work area every window on this backend reports.
    public LogicalRect workArea() {
        return workArea;
    }

    /// Changes it, for a test that wants a smaller screen or none of it reserved.
    public HeadlessBackend workArea(LogicalRect value) {
        this.workArea = Objects.requireNonNull(value, "workArea");
        return this;
    }

    /// The displays a test gave this backend, or null for the one implied by
    /// [#workArea()].
    private @Nullable List<Display> displays;

    /// Whether windows may be placed — see [#placesWindows(boolean)].
    private boolean placesWindows = true;

    /// Whether popups are see-through — see [#seeThroughPopups(boolean)].
    private boolean seeThroughPopups;

    /// Makes popups see-through, as on a compositing desktop, so a panel's shadow
    /// gets a margin to be drawn in. Off by default, so a popup is exactly its
    /// panel's size and every test that measures one keeps its numbers.
    ///
    /// @return this backend, for the fluent set-up the other seams read
    public HeadlessBackend seeThroughPopups(boolean value) {
        requireUiThread();
        this.seeThroughPopups = value;
        return this;
    }

    @Override
    public boolean seeThroughPopups(BackendWindow owner) {
        requireUiThread();
        return seeThroughPopups
                && owner instanceof HeadlessWindow parent
                && parent.backend() == this
                && parent.isOpen();
    }

    /// One display, `Headless`, whose usable bounds are [#workArea()] — or the
    /// ones a test set with [#displays(List)].
    @Override
    public List<Display> displays() {
        if (displays != null) {
            return displays;
        }
        var full = LogicalRect.of(
                Math.min(0, workArea.left()),
                Math.min(0, workArea.top()),
                Math.max(1920, workArea.right()) - Math.min(0, workArea.left()),
                Math.max(1080, workArea.bottom()) - Math.min(0, workArea.top()));
        return List.of(new Display(1, "Headless", full, workArea, scale, true));
    }

    /// Gives this backend a desktop of several displays — the case a window
    /// remembered on a monitor that has gone is about.
    ///
    /// A window's work area is then its own display's usable bounds.
    public HeadlessBackend displays(List<Display> value) {
        this.displays = List.copyOf(Objects.requireNonNull(value, "displays"));
        return this;
    }

    /// Whether a test set displays of its own.
    boolean hasOwnDisplays() {
        return displays != null;
    }

    /// True unless a test asked for a desktop that places windows itself, the
    /// way Wayland does.
    @Override
    public boolean placesWindows() {
        return placesWindows;
    }

    /// Behaves like Wayland when false: [BackendWindow#place] is refused and
    /// a window's position is nobody's business.
    public HeadlessBackend placesWindows(boolean value) {
        this.placesWindows = value;
        return this;
    }

    /// A popup, which this backend has because the SPI's rules need somewhere to
    /// be checked without a display.
    ///
    /// Never empty, unlike a real driver's: a backend with no platform under it
    /// has no driver to lack the capability. The `Optional` is still the SPI's,
    /// and [Sdl3Backend] is where it
    /// is genuinely empty — under SDL's `dummy` driver, which has no popups.
    @Override
    public Optional<BackendPopup> createPopup(BackendWindow owner, PopupSpec spec) {
        requireUiThread();
        requireOpen();
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(spec, "spec");
        if (!(owner instanceof HeadlessWindow parent) || parent.backend() != this) {
            throw new IllegalArgumentException(
                    "a popup's owner must be a window from this backend, and " + owner + " is not");
        }
        if (!parent.isOpen()) {
            throw new IllegalStateException("cannot open a popup on a window that has closed");
        }

        var popup = new HeadlessPopup(this, parent, spec, parent.scale());
        windows.add(popup);
        LOG.trace("created headless {} popup {} at {}", spec.kind(), spec.size(), spec.position());
        return Optional.of(popup);
    }

    /// The trays this backend has open. Never more than an application asked
    /// for; a real desktop imposes no limit either.
    private final List<HeadlessTray> trays = new ArrayList<>();

    /// A tray, which this backend has for the reason it has popups: the SPI's
    /// rules need somewhere to be checked without a platform.
    ///
    /// **Never empty**, unlike a real desktop's — see [HeadlessTray] for why this
    /// is the only place a tray menu's behaviour can be observed at all.
    @Override
    public Optional<BackendTray> createTray(TraySpec spec) {
        requireUiThread();
        requireOpen();
        Objects.requireNonNull(spec, "spec");

        var tray = new HeadlessTray(this, spec);
        trays.add(tray);
        LOG.debug("created headless tray with {} rows, tooltip {}", spec.items().size(), spec.tooltip());
        return Optional.of(tray);
    }

    /// The trays currently up, for a test that wants to find one it did not keep.
    public List<HeadlessTray> trays() {
        requireUiThread();
        return List.copyOf(trays);
    }

    void forget(HeadlessTray tray) {
        trays.remove(tray);
    }

    /// The session's clipboard, in memory.
    ///
    /// Narrowed to [HeadlessClipboard] rather than returned as the SPI type, for
    /// the reason [#fileDialogs()] is: a test that cannot reach
    /// [HeadlessClipboard#offer] or [HeadlessClipboard#refuseWrites] has to cast,
    /// and the cast would be the only thing in the test that knows which backend
    /// it is running on.
    @Override
    public HeadlessClipboard clipboard() {
        return clipboard;
    }

    private final HeadlessPrimarySelection primarySelection = new HeadlessPrimarySelection(this);

    private boolean primarySelectionPresent = true;

    /// The primary selection, in memory — **present** unless a test has turned it
    /// off with [#primarySelection(boolean)].
    ///
    /// Not narrowed, unlike [#clipboard()]: an `Optional<HeadlessPrimarySelection>`
    /// does not override an `Optional<PrimarySelection>`. A test reaches the
    /// seams through [#primaryBuffer()] instead.
    @Override
    public Optional<PrimarySelection> primarySelection() {
        requireUiThread();
        return primarySelectionPresent ? Optional.of(primarySelection) : Optional.empty();
    }

    /// Turns the primary selection on or off, for the test of a platform that has
    /// none — Windows, macOS, SDL's own drivers. On by default.
    ///
    /// @param present whether [#primarySelection()] answers with one from now on
    /// @return this backend, for a fluent set-up
    public HeadlessBackend primarySelection(boolean present) {
        requireUiThread();
        this.primarySelectionPresent = present;
        return this;
    }

    /// The buffer behind [#primarySelection()], whether or not it is currently
    /// offered — so a test of the absent case can prove nothing was written to it.
    public HeadlessPrimarySelection primaryBuffer() {
        requireUiThread();
        return primarySelection;
    }

    /// File dialogs a test scripts the answers to.
    ///
    /// Narrowed to [HeadlessFileDialogs] rather than returned as the SPI type,
    /// for the reason [#trays()] is public: a test that cannot reach
    /// `answerWith(...)` has to cast, and the cast would be the only thing in the
    /// test that knows which backend it is running on.
    @Override
    public HeadlessFileDialogs fileDialogs() {
        return fileDialogs;
    }

    @Override
    public List<BackendWindow> windows() {
        requireUiThread();
        return List.copyOf(windows);
    }

    @Override
    public int pumpEvents(EventSink sink, Duration timeout) {
        requireUiThread();
        requireOpen();
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative: " + timeout);
        }

        // A real backend blocks in the platform's event queue here. With nothing
        // to block on, parking for the timeout is what keeps a test's frame loop
        // from spinning -- and it is interruptible by wakeup() for the same
        // reason the real one is.
        if (pending.isEmpty() && !timeout.isZero() && !woken.get()) {
            var deadline = System.nanoTime() + timeout.toNanos();
            while (pending.isEmpty() && !woken.get()) {
                var remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                LockSupport.parkNanos(this, remaining);
                if (Thread.interrupted()) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        woken.set(false);

        // Drained into a list first: a sink that posts while handling an event
        // must not extend the pump it is inside, or a self-posting handler never
        // returns.
        var batch = new ArrayList<BackendEvent>(pending.size());
        while (!pending.isEmpty()) {
            batch.add(pending.poll());
        }
        for (var index = 0; index < batch.size(); index++) {
            var event = batch.get(index);
            // A frame request is satisfied by its event being delivered, so a
            // repaint asked for inside the handler survives into the next pump.
            if (event instanceof BackendEvent.FrameDue frame && frame.window() instanceof HeadlessWindow window) {
                window.frameDelivered();
            }
            if (event instanceof BackendEvent.Resized(HeadlessWindow window, var size, var _)
                    && window.backend() == this
                    && window.isOpen()) {
                window.applySize(size);
            }
            try {
                sink.accept(event);
            } catch (RuntimeException | Error e) {
                requeue(batch.subList(index + 1, batch.size()));
                throw e;
            }
        }
        return batch.size();
    }

    /// Puts back what a sink that threw never saw.
    ///
    /// [EventSink] promises that the events already delivered stay delivered and
    /// **the rest wait for the next pump**, and draining the queue into a batch
    /// is what made that a promise this backend could break: the batch is out of
    /// the queue before the first `accept`, so a handler that fails on the
    /// second of five used to take the other three with it. What goes that way
    /// is a pointer release that leaves a button held down, or a
    /// `FileDropCompleted` that leaves a drag open — the events whose job is to
    /// end something.
    ///
    /// At the **front**, in order: they were queued before whatever the failing
    /// handler managed to post on its way out, and they are still older than it.
    ///
    /// The event that threw is not among them. The sink saw it and did not cope,
    /// and offering it again would hand the same event to the same handler on
    /// every pump for as long as the caller kept pumping.
    ///
    /// Their side effects have not been applied — [#pumpEvents] applies those
    /// per event, immediately before handing it over — so they arrive next time
    /// exactly as they would have this time.
    ///
    /// @param undelivered the tail of the batch, oldest first
    private void requeue(List<BackendEvent> undelivered) {
        for (var index = undelivered.size() - 1; index >= 0; index--) {
            pending.addFirst(undelivered.get(index));
        }
    }

    @Override
    public void wakeup() {
        // No requireUiThread: this is the one method other threads may call.
        woken.set(true);
        LockSupport.unpark(uiThread);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        requireUiThread();
        closed = true;
        // Copied, because HeadlessWindow.close() removes itself from the list.
        for (var window : List.copyOf(windows)) {
            window.close();
        }
        // After the windows, whose read-back surfaces hold textures on its
        // device.
        var gpu = compositor;
        compositor = null;
        if (gpu != null) {
            gpu.close();
        }
        // And the trays, which belong to the application rather than to a window
        // and would otherwise outlive the backend that made them.
        for (var tray : List.copyOf(trays)) {
            tray.close();
        }
        windows.clear();
        pending.clear();
    }

    /// `:gpu`'s compositor, which renders this backend's GPU layers and reads
    /// them back; found the first time a
    /// window is asked for a surface, and closed with the backend.
    private @Nullable Compositor compositor;

    /// Whether looking found none, or the GPU is off: asked once.
    private boolean compositorAbsent;

    /// The compositor, or empty with no `:gpu` on the module path or with
    /// `goldberry.gpu=off`, which the sdl3 backend reads too. Finding it makes
    /// no device: the first layer rendered does.
    Optional<Compositor> compositor() {
        requireUiThread();
        if (compositor == null && !compositorAbsent) {
            var gpu = System.getProperty("goldberry.gpu", "");
            if (gpu.trim().toLowerCase(Locale.ROOT).equals("off")) {
                compositorAbsent = true;
            } else {
                compositor = ServiceLoader.load(Compositor.class).findFirst().orElse(null);
                compositorAbsent = compositor == null;
            }
        }
        return Optional.ofNullable(compositor);
    }

    /// Queues an event for the next [#pumpEvents].
    ///
    /// The headless equivalent of the platform doing something. Tests use it to
    /// drive resizes, scale changes and close requests through the same path a
    /// real backend would.
    public void post(BackendEvent event) {
        requireUiThread();
        requireOpen();
        pending.add(Objects.requireNonNull(event, "event"));
    }

    /// What this backend reports as the desktop's appearance. Null — "the desktop
    /// does not say" — until a test says otherwise, which is the right default for
    /// a backend with no desktop under it.
    private @Nullable SystemTheme systemTheme;

    /// Every URL handed to [#openUrl], in order — what a test asserts a `link`
    /// asked for, since there is no desktop here to open one.
    private final List<String> openedUrls = new ArrayList<>();

    /// Recorded rather than opened: there is no desktop. Answers true, so a
    /// caller's "the platform would not" path is a different test.
    @Override
    public boolean openUrl(String url) {
        requireUiThread();
        openedUrls.add(Objects.requireNonNull(url, "url"));
        return true;
    }

    /// What [#openUrl] was asked for, in order.
    public List<String> openedUrls() {
        return List.copyOf(openedUrls);
    }

    /// The pictures the last [#setCursorPictures] gave, empty until one does.
    private List<CursorPictures> cursorPictures = List.of();

    /// Recorded, because there is no pointer to show them on.
    @Override
    public void setCursorPictures(List<CursorPictures> pictures) {
        requireUiThread();
        cursorPictures = List.copyOf(Objects.requireNonNull(pictures, "pictures"));
    }

    /// What [#setCursorPictures] was last given.
    public List<CursorPictures> cursorPictures() {
        return cursorPictures;
    }

    @Override
    public Optional<SystemTheme> systemTheme() {
        return Optional.ofNullable(systemTheme);
    }

    /// What this backend says about the power, which is [PowerState#UNKNOWN]
    /// until a test sets something else.
    @Override
    public PowerState powerState() {
        return powerState;
    }

    /// Sets it, as a battery running down or a saving mode turned on would. No
    /// event follows, because none follows on a real desktop either: a window
    /// finds out the next time it asks.
    public void powerState(PowerState value) {
        this.powerState = Objects.requireNonNull(value, "value");
    }

    private volatile PowerState powerState = PowerState.UNKNOWN;

    /// What this backend says about motion, or empty for "the desktop does not
    /// say" — which is what it says until a test sets one.
    @Override
    public Optional<Boolean> reducedMotion() {
        return Optional.ofNullable(reducedMotion);
    }

    /// Sets it. No event follows, because none follows on a real desktop either.
    public void reducedMotion(@Nullable Boolean value) {
        this.reducedMotion = value;
    }

    private @Nullable Boolean reducedMotion;

    private DisplayPreferences displayPreferences = DisplayPreferences.NONE;

    /// What this backend says about the display switches: none on, until a
    /// test sets them.
    @Override
    public DisplayPreferences displayPreferences() {
        return displayPreferences;
    }

    /// Sets them. No event follows, as none follows on a real desktop.
    public void displayPreferences(DisplayPreferences value) {
        this.displayPreferences = Objects.requireNonNull(value, "value");
    }

    /// Sets the setting and posts the change **to every open window**, which is
    /// what a real desktop does: the appearance is the session's, and a
    /// [dev.goldberry.Host] is per window.
    ///
    /// Nothing is posted when the value has not changed, for the reason
    /// `WINDOW_MOVED` is deduplicated: a notification that reports no news is a
    /// rebuild nobody asked for.
    ///
    /// @param theme what the desktop now says, or null for "it does not say"
    public void systemTheme(@Nullable SystemTheme theme) {
        requireUiThread();
        if (theme == systemTheme) {
            return;
        }
        systemTheme = theme;
        if (theme == null) {
            // A desktop that has stopped saying anything reports no change: there
            // is no theme to hand a listener, and `systemTheme()` is how a caller
            // asks what it is now.
            return;
        }
        for (var window : windows) {
            post(new BackendEvent.SystemThemeChanged(window, theme));
        }
    }

    /// How many events are waiting.
    public int pendingEventCount() {
        requireUiThread();
        return pending.size();
    }

    /// Whether this backend has been closed.
    public boolean isClosed() {
        return closed;
    }

    /// Closes every popup belonging to `owner`, as the platform would.
    void closePopupsOf(HeadlessWindow owner) {
        // Copied: closing a popup removes it from the list being walked.
        for (var window : List.copyOf(windows)) {
            if (window instanceof HeadlessPopup popup && popup.owner() == owner) {
                popup.close();
            }
        }
    }

    /// Closes the top-level windows that belong to `parent`, as SDL does.
    void closeChildrenOf(HeadlessWindow parent) {
        for (var window : List.copyOf(windows)) {
            if (window.parentWindow().orElse(null) == parent) {
                window.close();
            }
        }
    }

    void forget(HeadlessWindow window) {
        windows.remove(window);
        pending.removeIf(event -> event.window() == window);
    }

    void requireUiThread() {
        if (Thread.currentThread() != uiThread) {
            throw new BackendException(
                    "the backend was called from " + Thread.currentThread().getName()
                            + " but belongs to " + uiThread.getName()
                            + ". Every call except wakeup() must be on the UI thread"
                            + " -- AppKit requires it, so the SPI requires it everywhere.");
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new BackendException("the headless backend is closed");
        }
    }
}
