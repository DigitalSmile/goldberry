package dev.goldberry;

import java.nio.ByteBuffer;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.bind.Subscription;
import dev.goldberry.frame.pacing.AnimationPacing;
import dev.goldberry.image.Image;
import dev.goldberry.input.PointerRouter;
import dev.goldberry.input.dragout.DragHandOff;
import dev.goldberry.input.dragout.DragOffer;
import dev.goldberry.input.drop.FileDrop;
import dev.goldberry.input.drop.TextDrop;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.input.tap.ModifierTaps;
import dev.goldberry.log.Logs;
import dev.goldberry.log.Startup;
import dev.goldberry.paint.Frame;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.GpuPlacement;
import dev.goldberry.render.PixelBuffer;
import dev.goldberry.render.desktop.DisplayPreferences;
import dev.goldberry.render.desktop.PowerState;
import dev.goldberry.render.desktop.SystemTheme;
import dev.goldberry.render.display.Display;
import dev.goldberry.render.display.DisplayLayout;
import dev.goldberry.render.dragout.DragPictures;
import dev.goldberry.render.dragout.DragRequest;
import dev.goldberry.render.dragout.OfferedData;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.render.model.PixelFormat;
import dev.goldberry.render.popup.BackendPopup;
import dev.goldberry.render.window.Attention;
import dev.goldberry.render.window.BackendWindow;
import dev.goldberry.render.window.IconImage;
import dev.goldberry.render.window.Ownership;
import dev.goldberry.render.window.PresentMode;
import dev.goldberry.render.window.Presentation;
import dev.goldberry.render.window.WindowSpec;
import dev.goldberry.stats.FrameRing;
import dev.goldberry.stats.FrameSample;
import dev.goldberry.stats.FrameStats;
import dev.goldberry.stats.PresentationTally;

/// A window on the screen.
///
/// Opening one starts the backend and the event loop if they are not already
/// running, so an application never names a backend, builds an event loop, or
/// writes a `switch` over backend events:
///
/// ```java
/// var window = Window.open("Hello", 960, 640);
/// window.onPaint(frame -> frame.fill(0xFF2E3440));
/// Goldberry.run();
/// ```
///
/// An application launched through [Goldberry#launch] has its window opened for
/// it and reaches it through [Host#window()], for the close hook, the cursor,
/// dropped files and text, and resize and scale notifications. Everything below
/// is still there — [dev.goldberry.render] is exported, and an application that
/// wants to drive the SPI directly can. This is the path for the ones that do
/// not.
///
/// Painting takes logical coordinates and the frame is the platform's own buffer
/// wherever it lends one. The handlers are called on the UI thread, which is the
/// thread that opened the first window, and everything here is confined to it;
/// work that is not instant belongs on [Goldberry#async], and its result comes
/// back here automatically. [#close()] closes the window, and the event loop ends
/// when the last window has closed.
///
/// Read more: [The low-level path](https://goldberry.dev/docs/guide/windows.html#the-low-level-path).
public final class Window implements AutoCloseable {

    private static final Logger LOG = Logs.of(Window.class);

    private final GoldberryRuntime runtime;
    private final BackendWindow window;

    private Consumer<Frame> painter = frame -> {};
    private Consumer<LogicalSize> resizeHandler = size -> {};
    private Consumer<LogicalPoint> moveHandler = position -> {};
    private Consumer<DisplayScale> scaleHandler = scale -> {};
    private Consumer<Presentation> presentationHandler = presentation -> {};

    /// How the last frame reached the screen; [Presentation.Cpu#UNDECIDED] until the
    /// first one did. See [#presentation()].
    private Presentation presentation = Presentation.Cpu.UNDECIDED;

    /// Where every presented frame went, for the launcher's exit line.
    private final PresentationTally presentations = new PresentationTally();

    /// The launcher's own resize and move hooks, beside the application's rather
    /// than in its slot.
    ///
    /// There is one public handler per window and the application owns it, so a
    /// handler set in `Application.start` must not be replaced by the launcher
    /// taking the same slot afterwards. These run first, and the application's
    /// handler runs after, whichever of the two was set last.
    private Consumer<LogicalSize> launcherResize = size -> {};

    private Consumer<LogicalPoint> launcherMove = position -> {};

    /// Everything listening for a file drop — a list rather than a single
    /// handler, because a window is one place and a drop concerns whatever is
    /// under the pointer: a board and a settings panel in the same window both
    /// have a use for one, and neither should overwrite the other's.
    private final List<Consumer<FileDrop>> dropListeners = new ArrayList<>();

    /// Everything listening for dropped text, a list for [#dropListeners]'
    /// reason.
    private final List<Consumer<TextDrop>> textDropListeners = new ArrayList<>();

    /// Everything listening for each presented frame. Replaced whole on every
    /// subscription and cancellation, so the frame path walks an immutable
    /// list by index and allocates nothing, and a listener may unsubscribe
    /// itself from inside its own call.
    private List<Consumer<FrameSample>> frameListeners = List.of();

    /// The paths of the gesture currently in progress, in the order they
    /// arrived. Cleared at the end of every gesture, whether or not anything was
    /// dropped.
    private final List<Path> dropping = new ArrayList<>();

    /// The lines of text of the gesture currently in progress. A second buffer
    /// rather than a shared one, because one gesture is a file drop **or** a text
    /// drop on every platform SDL supports and nothing should break if one ever
    /// sends both.
    private final List<String> droppingText = new ArrayList<>();

    /// Where the last event of the gesture said the pointer was.
    private float dropX;

    /// The offer of a drag out let go over this window, whose drop SDL's own
    /// target is about to report, or null.
    private @Nullable DragOffer expectedEcho;

    private float dropY;
    private BooleanSupplier closeHandler = () -> true;

    /// [BackendWindow#lateFrames()] as of the last frame, so the difference is
    /// what belongs to *this* one — the backend's counter is monotonic and this
    /// ring is a window over sixty frames.
    private long backendLateFrames;

    /// Frames painted and then refused by the platform, waiting for the next
    /// frame to bank them. Counted here because this is where the refusal is
    /// caught, and a frame nobody saw is late whatever the reason.
    private long refusedFrames;

    /// Whether this window has ever reached the screen. The first time is what
    /// the start-up timeline is measuring.
    private boolean everPresented;

    /// Reused between frames while the size holds. Repainting is the common case
    /// and a fresh multi-megabyte buffer per frame is a lot of garbage for
    /// something the backend copies out immediately.
    private @Nullable PixelBuffer cached;

    /// What this window's frame loop has been managing lately — the frame budget,
    /// made visible. Written once per painted frame and read by whatever is
    /// watching: a `hud`, or a test.
    private final FrameRing frames = new FrameRing();

    private Window(GoldberryRuntime runtime, BackendWindow window) {
        this.runtime = runtime;
        this.window = window;
    }

    /// Opens a window of the given logical size.
    ///
    /// The first call starts the toolkit on the calling thread, which becomes the
    /// UI thread for the process.
    public static Window open(String title, float width, float height) {
        return open(WindowSpec.of(title, LogicalSize.of(width, height)));
    }

    /// The window behind this one, for the calls that are the backend's rather
    /// than this class's — opening a popup parented to it.
    BackendWindow backendWindow() {
        return window;
    }

    /// Wraps a window the backend has already made — today, a popup.
    ///
    /// Everything above the SPI is the same for a popup as for a window: it is
    /// painted, it presents, its events arrive through the same pump and its
    /// pointer goes through a router. This is where that sameness is taken
    /// advantage of rather than reimplemented.
    static Window over(BackendWindow backendWindow) {
        Objects.requireNonNull(backendWindow, "backendWindow");
        var runtime = GoldberryRuntime.get();
        var window = new Window(runtime, backendWindow);
        runtime.register(backendWindow, window);
        window.repaint();
        return window;
    }

    /// Opens a window from a full specification — for the cases that need to say
    /// something about resizability, decorations, or where it opens.
    ///
    /// @throws IllegalArgumentException if the spec asks for an owner: only a
    ///         window opened through [Host#openWindow] has one to belong to
    public static Window open(WindowSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (spec.ownership() != Ownership.NONE) {
            throw new IllegalArgumentException("a window that belongs to another is opened through"
                    + " Host.openWindow, which knows which window that is; Window.open has no owner to give it");
        }
        return open(spec, null);
    }

    /// Opens a window, belonging to `owner` when the spec says it should.
    ///
    /// Everything that decides where and to whom happens here, while the window
    /// is still hidden: it appears where it was put, already above its owner.
    static Window open(WindowSpec spec, @Nullable Window owner) {
        var runtime = GoldberryRuntime.get();
        var backendWindow = runtime.backend().createWindow(spec);
        var window = new Window(runtime, backendWindow);
        runtime.register(backendWindow, window);
        if (owner != null && spec.ownership() != Ownership.NONE) {
            window.belongTo(owner, spec.ownership() == Ownership.MODAL);
        }
        window.placeable = runtime.backend().placesWindows();
        window.placeOpening(spec, owner);
        window.normalSize = spec.size();
        window.normalPosition = window.position().orElse(null);
        window.openingMaximized = spec.maximized();
        LOG.info(
                "window \"{}\" opened: {} at {} -> {}",
                spec.title(),
                backendWindow.size(),
                backendWindow.scale(),
                backendWindow.physicalSize());
        Startup.mark("window \"" + spec.title() + "\" open");
        window.repaint();
        return window;
    }

    /// Puts a new window where its spec asks, before it is first shown.
    ///
    /// An owned window with nowhere of its own to be is centred on its owner,
    /// which is where a dialog belongs.
    private void placeOpening(WindowSpec spec, @Nullable Window owner) {
        var backend = runtime.backend();
        if (!backend.placesWindows()) {
            if (spec.position() != null || spec.display() != null) {
                LOG.debug("this desktop places windows itself; \"{}\" opens where it puts it", spec.title());
            }
            return;
        }
        var layout = new DisplayLayout(backend.displays());
        var at = layout.opening(spec.size(), spec.position(), spec.display());
        if (at.isEmpty() && owner != null && spec.ownership() != Ownership.NONE) {
            var origin = owner.position();
            if (origin.isPresent()) {
                var around = new LogicalRect(origin.get(), owner.size());
                var centred = DisplayLayout.centred(spec.size(), around);
                at = Optional.of(layout.clamp(new LogicalRect(centred, spec.size())));
            }
        }
        at.ifPresent(window::place);
    }

    // --- where the window is ---------------------------------------------------

    /// The size this window returns to when it stops being maximized or
    /// fullscreen — see [#normalBounds()].
    private LogicalSize normalSize = LogicalSize.of(1, 1);

    /// Where it returns to, or null where the platform does not say.
    private @Nullable LogicalPoint normalPosition;

    /// Whether the platform lets this window be placed and says where it is —
    /// asked once, as it opens, so the answer outlives the backend.
    private boolean placeable;

    /// Set while a window that asked to open maximized has not yet heard the
    /// platform say so: the size it reports in between is the maximized one.
    private boolean openingMaximized;

    /// Where this window's top-left is, in the desktop's coordinates — the
    /// space [Display#bounds()] is in.
    ///
    /// What an application saves when the window closes and hands back to
    /// [WindowSpec#withPosition] the next time it opens.
    ///
    /// **Empty on Wayland**, which places every window itself and tells no
    /// application where, and once the window has closed.
    ///
    /// Read more: [Where a window opens](https://goldberry.dev/docs/guide/windows.html#where-a-window-opens).
    public Optional<LogicalPoint> position() {
        if (!window.isOpen() || !placeable) {
            return Optional.empty();
        }
        return window.position();
    }

    /// Asks for this window's top-left to be at `position`, in the desktop's
    /// coordinates.
    ///
    /// **Clamped** first, onto the display most of the window would be on —
    /// or the nearest — so a position saved on a monitor that has since gone
    /// still lands somewhere the user can see. A request, like a resize: the
    /// move arrives through [#onMove], and [#position()] reads it then.
    ///
    /// @return false where the platform will not place a window, which is
    ///         Wayland, or once the window has closed
    public boolean move(LogicalPoint position) {
        Objects.requireNonNull(position, "position");
        if (!window.isOpen()) {
            return false;
        }
        var layout = new DisplayLayout(runtime.backend().displays());
        return window.place(layout.clamp(new LogicalRect(position, size())));
    }

    /// The display this window is mostly on, or empty where the platform will
    /// not say.
    ///
    /// Its [Display#name()] is what to save beside [#position()]: the
    /// fallback [WindowSpec#withDisplay] opens on when the position is on no
    /// display any more.
    public Optional<Display> display() {
        return window.isOpen() ? window.display() : Optional.empty();
    }

    /// The displays connected now, the primary one first; empty where the
    /// platform names none.
    public List<Display> displays() {
        return runtime.backend().displays();
    }

    /// The bounds this window has when it is neither maximized nor
    /// fullscreen — the ones to save, so that a window closed maximized opens
    /// maximized *and* restores to the size the user last gave it.
    ///
    /// Tracked from the moves and resizes the platform reported while the
    /// window was neither, and still answered once the window has closed —
    /// which is when an application usually saves it. Empty on Wayland, where
    /// no position is ever reported: save [#normalSize()] alone there.
    public Optional<LogicalRect> normalBounds() {
        var at = normalPosition;
        return at == null ? Optional.empty() : Optional.of(new LogicalRect(at, normalSize));
    }

    /// The size of [#normalBounds()], which every platform can answer.
    public LogicalSize normalSize() {
        return normalSize;
    }

    /// Whether this window is in a state whose geometry is not its own.
    private boolean outOfNormal() {
        return maximized || fullscreen || openingMaximized;
    }

    // --- attention -------------------------------------------------------------

    /// Asks the desktop to draw the user's eye to this window: a bounce of the
    /// dock icon on macOS, a flashing taskbar button on Windows, and the
    /// urgency hint on X11, which the desktop shows its own way.
    ///
    /// For something that finished, or failed, while the user was looking at
    /// another application. Not a notification: it says *which* window, and
    /// nothing about why.
    ///
    /// Read more: [Asking for attention](https://goldberry.dev/docs/guide/windows.html#asking-for-attention).
    ///
    /// @return false where the platform has no way to, or the window has
    ///         closed
    public boolean requestAttention(Attention attention) {
        Objects.requireNonNull(attention, "attention");
        return window.isOpen() && window.requestAttention(attention);
    }

    /// Withdraws a [#requestAttention] that is still in force.
    ///
    /// @return false where the platform has no way to, or the window has
    ///         closed
    public boolean cancelAttention() {
        return window.isOpen() && window.cancelAttention();
    }

    /// Brings this window to the front and asks for the keyboard — for a
    /// second window that is already open when it is asked for again.
    ///
    /// A desktop may refuse to take the keyboard from another application, and
    /// flash the window instead.
    ///
    /// @return false where the platform refused, or the window has closed
    public boolean raise() {
        return window.isOpen() && window.raise();
    }

    // --- belonging to another window --------------------------------------------

    /// Makes this window belong to `owner`, and modal for it when `modal`.
    private void belongTo(Window owner, boolean modal) {
        if (!window.parent(owner.window)) {
            LOG.debug("the platform would not make \"{}\" belong to \"{}\"", window.title(), owner.title());
            return;
        }
        if (modal && !window.modal(true)) {
            LOG.debug("the platform would not make \"{}\" modal; the toolkit still blocks its owner", window.title());
        }
    }

    /// Run when input arrives while this window is blocked, or null while it
    /// is not — see [#blockInput].
    private @Nullable Runnable blocked;

    /// Stops this window taking input while a modal window of its own is open,
    /// or starts it again when `onPress` is null.
    ///
    /// Not left to the platform: Windows disables a modal window's owner, but an
    /// X11 window manager may not, and a click in the window under a modal one
    /// must not reach it on any desktop. A press runs `onPress`, which brings
    /// the modal window back to the front.
    void blockInput(@Nullable Runnable onPress) {
        var wasBlocked = blocked != null;
        blocked = onPress;
        if (onPress != null && !wasBlocked && router != null) {
            // The hover would otherwise stay lit on whatever the pointer was
            // over, a control that can no longer be pressed.
            router.pointerExited();
            repaintIfRestyled();
        }
    }

    /// Whether `event` is input this window is not taking now — and, for a
    /// press, what it does instead.
    boolean swallowedWhileBlocked(dev.goldberry.render.event.BackendEvent event) {
        var onPress = blocked;
        if (onPress == null) {
            return false;
        }
        return switch (event) {
            case dev.goldberry.render.event.BackendEvent.PointerPressed _ -> {
                onPress.run();
                yield true;
            }
            case dev.goldberry.render.event.BackendEvent.PointerMoved _,
                    dev.goldberry.render.event.BackendEvent.PointerReleased _,
                    dev.goldberry.render.event.BackendEvent.PointerWheel _,
                    dev.goldberry.render.event.BackendEvent.PointerPinch _,
                    dev.goldberry.render.event.BackendEvent.KeyPressed _,
                    dev.goldberry.render.event.BackendEvent.KeyReleased _,
                    dev.goldberry.render.event.BackendEvent.TextInput _,
                    dev.goldberry.render.event.BackendEvent.TextEditing _,
                    dev.goldberry.render.event.BackendEvent.FileDropped _,
                    dev.goldberry.render.event.BackendEvent.TextDropped _,
                    dev.goldberry.render.event.BackendEvent.FileDropCompleted _ -> true;
            default -> false;
        };
    }

    /// The launcher's close hook, run as [#close()] begins — while the window
    /// is still open, so what belongs to it can be closed first.
    private Runnable launcherClose = () -> {};

    void launcherOnClose(Runnable hook) {
        this.launcherClose = Objects.requireNonNull(hook, "hook");
    }

    /// Sets what to draw. Called on the UI thread whenever the window needs a
    /// frame, and never for a window that is not visible.
    public Window onPaint(Consumer<Frame> painter) {
        this.painter = Objects.requireNonNull(painter, "painter");
        return repaintAnd();
    }

    /// Called after the window's logical size changes. A repaint is already
    /// scheduled; this is for anything else that has to react.
    ///
    /// The application's slot: the launcher has its own and does not take this
    /// one, so a handler set in `Application.start` stays set.
    public Window onResize(Consumer<LogicalSize> handler) {
        this.resizeHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// The launcher's resize hook — see [#launcherResize].
    void launcherOnResize(Consumer<LogicalSize> handler) {
        this.launcherResize = Objects.requireNonNull(handler, "handler");
    }

    /// The launcher's move hook — see [#launcherResize].
    void launcherOnMove(Consumer<LogicalPoint> handler) {
        this.launcherMove = Objects.requireNonNull(handler, "handler");
    }

    /// Called after the window's top-left corner moves on the desktop.
    ///
    /// **No repaint is scheduled, and that is the difference from
    /// [#onResize].** Nothing inside the window moved, so its last frame is
    /// still correct; what moved is the window's own coordinate space relative
    /// to the screen's edges, which is a question only something placing another
    /// window against them has to ask.
    public Window onMove(Consumer<LogicalPoint> handler) {
        this.moveHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// Counts a presented frame, and says so when it went another way than the
    /// one before: one INFO line, with the path first so it is the thing a
    /// reader's eye and a `grep` land on.
    private void presentedThrough(Presentation now) {
        presentations.count(now);
        if (now.equals(presentation)) {
            return;
        }
        var first = presentation == Presentation.Cpu.UNDECIDED;
        presentation = now;
        LOG.info("[{}] \"{}\" {} {}", now.path(), window.title(), first ? "presents" : "now presents", now.describe());
        presentationHandler.accept(now);
    }

    /// Called when the window moves to a display with a different scale. The
    /// logical size is unchanged — only the resolution it is drawn at.
    public Window onScaleChange(Consumer<DisplayScale> handler) {
        this.scaleHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// How this window's frames reach the screen: through the GPU, or on the CPU
    /// and why.
    ///
    /// As of the last frame presented, and [Presentation.Cpu#UNDECIDED] before the
    /// first, since a window chooses at its first frame. Each change is logged as
    /// one INFO line too; see
    /// [Which way a window presents](https://goldberry.dev/docs/guide/logging.html#which-way-a-window-presents).
    public Presentation presentation() {
        return presentation;
    }

    /// Called when the window starts presenting another way, after the frame
    /// that did: its first frame, a window of `goldberry.gpu.composite=auto`
    /// taking the GPU for its layers and giving it back, a GPU that failed.
    ///
    /// Each change is logged too, at INFO, as one line tagged `[GPU]` or `[CPU]`.
    public Window onPresentationChange(Consumer<Presentation> handler) {
        this.presentationHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// The present mode this window is in now: what a swapchain was set to,
    /// which is the mode asked for or the nearest the driver has, or how the
    /// window surface presents while the window is on the CPU.
    public PresentMode presentMode() {
        return window.presentMode();
    }

    /// Asks this window to present in `mode`, from its next frame: a game's
    /// vertical-sync setting. A driver without `mode` gets the nearest it has
    /// ([PresentMode#fallbacks]), and [#presentMode()] says which. A window on
    /// the CPU keeps the request and takes it when it moves to the GPU.
    ///
    /// `goldberry.backend.vsync=false` makes [PresentMode#MAILBOX] the
    /// request a window opens with; this changes it from then on.
    public Window presentMode(PresentMode mode) {
        Objects.requireNonNull(mode, "mode");
        window.requestPresentMode(mode);
        return this;
    }

    /// The frame cap, in frames a second, or zero for none.
    public double frameCap() {
        return window.frameCap();
    }

    /// Holds this window to at most `hertz` frames a second, from its next
    /// frame, or lifts the cap for zero: a game's frame-rate limit.
    ///
    /// A window in [PresentMode#VSYNC] is painted at most once a refresh, so
    /// a cap above the display's rate changes nothing there; in
    /// [PresentMode#MAILBOX] or [PresentMode#IMMEDIATE] the cap is the only
    /// limit. A frame the cap holds back is not counted late.
    ///
    /// @throws IllegalArgumentException when `hertz` is negative or not finite
    public Window frameCap(double hertz) {
        window.frameCap(hertz);
        return this;
    }

    /// Where this window's frames went over its life: how many through the GPU
    /// and how many on the CPU.
    public PresentationTally presentations() {
        return presentations;
    }

    /// What the desktop's appearance is set to, or empty where it does not say.
    ///
    /// The session's answer rather than this window's — there is one desktop — and
    /// it is here because a window is what an application without a [Host] holds.
    /// See [Host#systemTheme()], which is the same answer through the ordinary
    /// route. Empty is a different answer from light: the first is a default, the
    /// second a theme, and the toolkit chooses nothing with either.
    public java.util.Optional<SystemTheme> systemTheme() {
        return runtime.backend().systemTheme();
    }

    /// Whether the desktop asks for less movement — its reduce-motion switch, read
    /// rather than set.
    ///
    /// **The toolkit acts on this one**, unlike the theme: a renderer built by
    /// [Goldberry#launch] starts with `reducedMotion` set from it, because
    /// obeying an accessibility preference is not a matter of taste the way a
    /// colour scheme is. An application that disagrees says so on its own
    /// renderer.
    ///
    /// Empty where the desktop does not say, and no event follows a change — see
    /// [dev.goldberry.render.Backend#reducedMotion()].
    public java.util.Optional<Boolean> reducedMotion() {
        return runtime.backend().reducedMotion();
    }

    /// The desktop's display accessibility switches: more contrast, forced
    /// colours, less transparency, each off where the desktop does not say.
    ///
    /// [Goldberry#launch]'s renderer is told them, which is what
    /// `@media (prefers-contrast: more)` and the rest answer from.
    public DisplayPreferences displayPreferences() {
        return runtime.backend().displayPreferences();
    }

    /// Called after the desktop's light-or-dark setting changes, on the UI thread.
    ///
    /// Once a day on any desktop with a sunset schedule, and at any time on one
    /// where the user flips the switch — which is why this exists at all: asking
    /// once at start-up answers the first question and none of the later ones.
    ///
    /// **No repaint is scheduled**, for [#onMove]'s reason: nothing in the window
    /// changed. What to *do* about a new setting is the application's decision, and
    /// the frame comes from whatever it changes.
    public Window onSystemThemeChanged(Consumer<SystemTheme> handler) {
        this.systemThemeHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// Called when files are dropped on this window.
    ///
    /// **Once per gesture**, with every file that was dropped and the point in
    /// the window they landed on. A desktop reports a drop as a beginning, a
    /// moving position, one event per file and an end; reassembling that is done
    /// here so that every application does not do it slightly differently.
    ///
    /// A [Subscription] rather than a setter, unlike the handlers above it, and
    /// the difference is real: the others answer a question about the *window* —
    /// how big it is, where it is, whether it may close — and there is one answer
    /// to each. A drop is aimed at whatever is under the pointer, which in one
    /// window is any number of things, so a second listener must not silently
    /// replace the first. Close the subscription to stop listening.
    ///
    /// **Nothing is read and nothing is checked.** The paths are names the
    /// platform handed over; whether they exist, can be opened or are what they
    /// claim to be are questions for whoever accepted the drop. A name Java's
    /// file system will not accept at all is dropped with a log rather than
    /// taking the gesture down.
    ///
    /// ```java
    /// window.onFileDrop(drop -> board.place(drop.first(), drop.at()));
    /// ```
    ///
    /// Read more: [Dropped files and text](https://goldberry.dev/docs/guide/input.html#dropped-files-and-text).
    public Subscription onFileDrop(Consumer<FileDrop> listener) {
        Objects.requireNonNull(listener, "listener");
        dropListeners.add(listener);
        return () -> dropListeners.remove(listener);
    }

    /// Called when text is dropped on this window.
    ///
    /// [#onFileDrop]'s twin, down to the `Subscription`, because the platform
    /// reports the two gestures identically: a beginning, a moving position, one
    /// event per **line** of text, and the same end a file drop has.
    ///
    /// **Once per gesture, with the lines.** SDL splits the dropped payload on
    /// `\r\n` and raises one event per piece, so the separators are gone before
    /// Java sees any of it — [TextDrop#text()] joins them back with `\n` and says
    /// that the `\n` is ours. A one-line drop, which is nearly every drop, has
    /// nothing to reconstruct.
    ///
    /// **Nothing is interpreted.** A dropped URL is a line of text; if an
    /// application wants to treat it as a file it says so itself.
    ///
    /// A drag that dropped nothing, or dropped files, raises nothing here — the
    /// two kinds share a gesture and are still two events.
    ///
    /// ```java
    /// window.onTextDrop(drop -> field.insert(drop.text()));
    /// ```
    ///
    /// Read more: [Dropped files and text](https://goldberry.dev/docs/guide/input.html#dropped-files-and-text).
    public Subscription onTextDrop(Consumer<TextDrop> listener) {
        Objects.requireNonNull(listener, "listener");
        textDropListeners.add(listener);
        return () -> textDropListeners.remove(listener);
    }

    /// Decides what happens when the user asks to close the window.
    ///
    /// Return `false` to keep it open — which is how an "unsaved changes?" prompt
    /// works. The default closes.
    public Window onCloseRequest(BooleanSupplier handler) {
        this.closeHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /// Asks for a repaint. Coalesced: calling it ten times before the next frame
    /// draws once.
    public void repaint() {
        if (window.isOpen()) {
            window.requestFrame();
        }
    }

    /// The window's size in logical pixels — the units to lay out in.
    public LogicalSize size() {
        return window.size();
    }

    /// The size of the frame buffer behind the window.
    public PhysicalSize pixelSize() {
        return window.physicalSize();
    }

    /// The smallest size the **user** may drag this window down to, in logical
    /// pixels, or a zero size for "no minimum".
    public LogicalSize minimumSize() {
        return window.minimumSize();
    }

    /// Sets the floor the user may drag this window down to.
    ///
    /// The window manager enforces it: the pointer stops at the edge, so the
    /// window is never a size the layout cannot take. That is the whole reason
    /// this is not a check in a resize handler — by the time a handler sees the
    /// size, the frame is already wrong.
    ///
    /// **This does not grow a window that is already smaller.** A floor is about
    /// what the user may do next, and resizing a window out from under whoever is
    /// looking at it is not that; ask for [WindowSpec#withMinimumSize] at open
    /// time, which refuses the contradiction rather than resolving it.
    ///
    /// A zero width or height removes the constraint on that axis.
    ///
    /// @param minimum the floor, in logical pixels
    public Window minimumSize(LogicalSize minimum) {
        window.setMinimumSize(Objects.requireNonNull(minimum, "minimum"));
        return this;
    }

    /// Asks for the window to be resized, in logical pixels.
    ///
    /// **A request.** The window manager decides when it happens, and may clamp
    /// it to [#minimumSize()] or refuse it outright, so [#size()] may still be
    /// the old one immediately afterwards; what it decided arrives through
    /// [#onResize] like any other resize. A closed window ignores it, because
    /// there is nothing left to size.
    ///
    /// The launcher's `--resize=WxH` is this, one pixel a frame, which is what a
    /// drag produces and what a frame loop has to be measured under.
    ///
    /// @param size the size asked for; both sides positive
    public void resize(LogicalSize size) {
        Objects.requireNonNull(size, "size");
        if (window.isOpen()) {
            window.resize(size);
        }
    }

    /// The scale of the display the window is on. Fractional in the ordinary
    /// case: 125% and 150% are what most laptops ship with.
    public DisplayScale scale() {
        return window.scale();
    }

    /// The title currently reported by the backend.
    public String title() {
        return window.title();
    }

    /// Sets the window title.
    public Window title(String title) {
        window.setTitle(title);
        return this;
    }

    /// Sets the picture the taskbar, the dock and the window switcher show for
    /// this window, from several sizes of one image.
    ///
    /// **Several sizes, not one scaled.** Windows wants 16 and 32, a dock wants 48
    /// or more, and scaling one PNG down is the blur a hand-drawn icon set exists
    /// to avoid. The platform picks among them, and the backend decides which one
    /// is the base the platform scales from.
    ///
    /// @param images the sizes, in any order; empty leaves the platform's own icon
    /// @return whether the platform took it. False on a backend with no desktop,
    ///         on a library built before the call existed, on macOS (whose dock
    ///         shows the bundle's icon), and on a Wayland compositor without
    ///         `xdg-toplevel-icon`.
    public boolean icon(List<Image> images) {
        Objects.requireNonNull(images, "images");
        if (images.isEmpty() || !window.isOpen()) {
            return false;
        }
        var icons = images.stream()
                .map(image -> IconImage.of(image.width(), image.height(), image::argb))
                .toList();
        return window.setIcon(icons);
    }

    /// Whether the backend window is still open and usable.
    public boolean isOpen() {
        return window.isOpen();
    }

    /// Closes the window. The event loop ends when the last one closes.
    @Override
    public void close() {
        if (!window.isOpen()) {
            return;
        }
        // First, while this window is still open: the windows that belong to
        // it go before it does, as they would on the platform.
        var hook = launcherClose;
        launcherClose = () -> {};
        hook.run();
        if (!window.isOpen()) {
            return;
        }
        if (window instanceof BackendPopup) {
            // A popup opens and closes as often as a menu is used; at INFO it
            // would be the only thing in an application's log.
            LOG.trace("popup closed");
        } else {
            LOG.info("window \"{}\" closed", window.title());
        }
        runtime.forget(window);
        window.close();
        cached = null;
    }

    /// What the painter reported as changed since the last frame, or empty for
    /// "assume everything".
    ///
    /// Set from inside the paint callback by an application that keeps a
    /// `RenderTree` — it is the only thing that knows what moved. Cleared after
    /// every present, so a frame that says nothing gets the whole window, which
    /// is the safe answer and the one every caller had before this existed.
    /// Null, not empty. An **empty** list is a caller saying "nothing changed,
    /// upload nothing", which is what a still window reports and is the whole
    /// point; null is a caller that has not said anything, which has to mean the
    /// whole frame.
    private @Nullable List<DamageRect> damage;

    /// Reports which regions of this frame differ from the last one.
    ///
    /// Call inside `onPaint`, after painting:
    ///
    /// ```java
    /// render.update(frame, renderer.render(tree));
    /// render.paint(frame);
    /// window.damaged(render.damage(frame));
    /// ```
    ///
    /// The backend uploads only these rectangles where the platform lets it. It
    /// is advisory in the strict sense — the pixels outside them are still
    /// whatever was painted — so a caller that gets it wrong shows a stale
    /// region rather than a corrupt one.
    ///
    /// **Ignored on a frame that could not be repainted in part.** If
    /// [#canRepaintPartially()] said no, the buffer had no previous contents to
    /// build on, the painter was expected to draw everything, and uploading a
    /// subset of it would leave the rest of the window showing whatever the
    /// platform had there. So the whole frame goes up and what is reported here
    /// is not consulted. A painter therefore reports what *changed*
    /// and never has to reason about what the surface underneath it still holds.
    public Window damaged(List<DamageRect> regions) {
        this.damage = List.copyOf(Objects.requireNonNull(regions, "regions"));
        return this;
    }

    /// The buffer the previous frame was painted into, by identity.
    ///
    /// A backend may promise it retains contents and still hand back a *different*
    /// buffer — rotating between two, or reallocating after a resize. Identity is
    /// what catches that, and it is checked separately from the promise because
    /// they fail independently.
    private @Nullable PixelBuffer lastTarget;

    /// Whether the frame currently being painted may be repainted in part.
    private boolean partialRepaint;

    /// The GPU layers the window showed after its last frame, in paint order:
    /// what that frame placed, and what a partial repaint kept.
    private List<GpuPlacement> gpuLayers = List.of();

    /// Whether only the damaged region of this frame needs repainting.
    ///
    /// **Valid only inside the paint callback.** Three things have to hold, and
    /// they fail independently:
    ///
    /// 1. the backend promises the buffer keeps its contents
    ///    ([BackendWindow#retainsFrameContents()]);
    /// 2. it is the *same* buffer as last frame, not a rotated or reallocated one;
    /// 3. there was a last frame at this size at all.
    ///
    /// When it is false the answer is a full repaint, which is what every frame
    /// did before this existed:
    ///
    /// ```java
    /// var damage = render.damage(frame);
    /// if (window.canRepaintPartially()) {
    ///     render.paint(frame, damage);
    /// } else {
    ///     render.paint(frame);
    /// }
    /// window.damaged(damage);
    /// ```
    ///
    /// `damaged` is called the same way either way: what is reported is what
    /// changed, and a frame this returned false for is uploaded whole regardless.
    public boolean canRepaintPartially() {
        return partialRepaint;
    }

    /// What this window's frame loop has been managing over the last frames.
    ///
    /// Live: the same object every call, updated as frames are painted, so a
    /// widget that keeps it keeps something current rather than a snapshot that
    /// went stale the moment it was taken.
    ///
    /// Reading it costs the arithmetic of a mean over at most
    /// [FrameStats#capacity] frames and allocates nothing, which is what makes it
    /// safe to ask inside a `build` that runs every frame.
    public FrameStats frames() {
        return frames;
    }

    /// Calls `listener` once per frame this window presents, after the present,
    /// with that frame's timings: what a game's own frame report or a hitch
    /// logger records, where [#frames] has only the last second's spread.
    ///
    /// ```java
    /// window.onFrame(frame -> {
    ///     if (frame.intervalNanos() > 25_000_000) {
    ///         log.warn("hitch: {}", frame.copy());
    ///     }
    /// });
    /// ```
    ///
    /// The listener is handed **the same [FrameSample] every frame**, a view
    /// over the window's ring, so listening allocates nothing; it reads the
    /// frame just presented while the listener runs, and [FrameSample#copy]
    /// keeps one. A frame the platform refused, during a resize, is not
    /// presented and is not heard; the next frame's [FrameSample#lateRefreshes]
    /// counts it.
    ///
    /// On the UI thread, inside the frame loop: a listener that blocks holds up
    /// the next frame.
    ///
    /// Read more: [Measuring](https://goldberry.dev/docs/performance/measuring.html#per-frame-timings-at-trace).
    public Subscription onFrame(Consumer<FrameSample> listener) {
        Objects.requireNonNull(listener, "listener");
        var added = new ArrayList<>(frameListeners);
        added.add(listener);
        frameListeners = List.copyOf(added);
        return () -> {
            var kept = new ArrayList<>(frameListeners);
            if (kept.remove(listener)) {
                frameListeners = List.copyOf(kept);
            }
        };
    }

    /// Tells every frame listener about the frame just presented.
    private void framePresented() {
        var listeners = frameListeners;
        if (listeners.isEmpty()) {
            return;
        }
        var newest = frames.newest();
        for (var i = 0; i < listeners.size(); i++) {
            listeners.get(i).accept(newest);
        }
    }

    /// The last frame this window presented, as the screen shows it: GPU
    /// layers and all, whether the window is composited or reads them back.
    /// What a test compares with a reference, and what `--capture=` writes.
    ///
    /// Empty before the first frame, and on a backend that cannot read its
    /// window back. Waits for the GPU where the window is composited.
    public Optional<Image> capture() {
        return window.capture().map(Window::direct);
    }

    /// `pixels` in direct memory, which an image drawn or encoded needs.
    private static Image direct(PixelBuffer pixels) {
        var source = pixels.pixels();
        if (source.isDirect() && pixels.stride() == pixels.size().width() * 4) {
            return Image.of(pixels);
        }
        var rowBytes = pixels.size().width() * 4;
        var copy = ByteBuffer.allocateDirect(rowBytes * pixels.size().height()).order(source.order());
        for (var y = 0; y < pixels.size().height(); y++) {
            copy.put(y * rowBytes, source, source.position() + y * pixels.stride(), rowBytes);
        }
        return Image.of(new PixelBuffer(pixels.size(), pixels.format(), rowBytes, copy));
    }

    /// The same ring, as the thing that can be written to.
    ///
    /// Package-private, because [#frames] is the reading half and everything
    /// outside this package is a reader — the one writer is the launcher's
    /// painter, which times the stages a `hud` shows.
    FrameRing frameRing() {
        return frames;
    }

    void paint() {
        if (!window.isOpen()) {
            return;
        }
        var size = window.physicalSize();
        if (size.isEmpty()) {
            // Minimized, or mid-resize on a compositor that reports zero. There
            // is nothing to draw into and nothing to show.
            return;
        }
        var traced = LOG.isTraceEnabled();
        // Ungated, unlike the four readings below it: this pair is what
        // [#frames] is made of, and a frame rate that only exists at TRACE would
        // be a diagnostic you have to change the logging configuration to see —
        // and would then be measuring a loop that is also writing a line per
        // frame. Two `nanoTime` calls against a frame is not a cost worth an if.
        var started = System.nanoTime();

        // Paint into the platform's own buffer when it lends one. Otherwise
        // rasterize into ours and let the backend copy -- which is a full frame of
        // memory traffic per frame, so it is the fallback rather than the plan.
        var borrowed = window.acquireFrame();
        PixelBuffer target;
        if (borrowed.isPresent()) {
            target = borrowed.get();
            if (!target.size().equals(size)) {
                // The platform's buffer disagrees with the size just read: a
                // resize landed between the two. Its size is the authoritative
                // one, since it is what will be shown.
                size = target.size();
            }
        } else {
            if (cached == null || !cached.size().equals(size)) {
                LOG.trace("allocating a {} frame buffer", size);
                cached = PixelBuffer.allocate(size, PixelFormat.BGRA32_PREMULTIPLIED);
            }
            target = cached;
        }
        // Decided before the painter runs, because the clip has to be in place
        // before anything is drawn -- and recorded on the window rather than
        // passed, because the painter is an application's lambda and this is one
        // more argument it should not have to thread through.
        // Two sources, two answers. A buffer the backend lent is the backend's
        // to promise about. The fallback buffer is *this* window's -- allocated
        // here, reused here, and disturbed by nothing between frames -- so it
        // retains by construction, whatever the backend says about its own.
        //
        // Two conjuncts, not three. `target.size().equals(size)` stood here and
        // is always true by the time it is read: the borrowed branch above
        // *reassigns* `size` to the buffer's own, and the cached branch allocates
        // a new buffer whenever the sizes disagree. A condition that cannot be
        // false says nothing about the frame.
        partialRepaint = (borrowed.isEmpty() || window.retainsFrameContents()) && target == lastTarget;
        lastTarget = target;

        var allocated = traced ? System.nanoTime() : 0L;

        // Ended before the timestamp and before presenting, in that order: a
        // Blend2D context may still have work in flight, and presenting pixels
        // it has not finished with shows a half-drawn frame. The `finally` is
        // what keeps a painter that throws from leaving the context attached to
        // the platform's surface.
        // Asked after `acquireFrame`, which is where a window changes how it
        // presents: the answer holds until this frame is presented.
        var gpu = window.gpuSurface();
        var frame =
                gpu.isPresent() ? Frame.over(target, window.scale(), gpu.get()) : Frame.over(target, window.scale());
        var built = traced ? System.nanoTime() : 0L;
        long drawn;
        try {
            painter.accept(frame);
        } finally {
            drawn = traced ? System.nanoTime() : 0L;
            frame.end();
        }
        var painted = System.nanoTime();
        if (!everPresented) {
            Startup.mark("first frame rasterized");
        }

        // Every layer on screen, which after a partial repaint includes the ones
        // it did not reach, handed over before the present that draws them.
        if (gpu.isPresent()) {
            gpuLayers = GpuLayers.merge(gpuLayers, frame.gpuPlacements(), partialRepaint ? damage : null);
            gpu.get().placed(gpuLayers);
        } else {
            gpuLayers = List.of();
        }

        // What went missing between the last frame and this one, from the two
        // things that can tell: the backend's pacer, whose counter is monotonic
        // and so is read as a difference, and the refusals this window caught
        // itself. Before `record`, which is what banks it.
        var lateNow = window.lateFrames();
        frames.late(Math.max(0L, lateNow - backendLateFrames) + refusedFrames);
        backendLateFrames = lateNow;
        refusedFrames = 0;

        // Before `present`, and counted even when that throws: the frame was
        // painted, and a frame the platform then refused because the window was
        // resized under it is a frame this loop still spent (see the catch).
        frames.record(started, painted);
        // Asked of the backend on every frame and cached there: it changes only
        // when the window moves monitors, and a `hud` needs it to know what a
        // frame's budget actually is.
        frames.displayHertz(window.refreshRate());
        // The pacing the frame was held to, which a `hud` shows and judges
        // the frame's budget by.
        frames.pacing(window.presentMode(), window.frameCap());

        var frameSize = size;
        try {
            // Clamped to the whole frame when this one could not be repainted in
            // part, whatever the painter reported.
            //
            // The two are not the same question and it took a resize to show it.
            // What `damaged` reports is which regions *changed*; what `present`
            // uploads has to be every region that is not already correct on the
            // platform's surface. At a steady size those coincide, because the
            // surface holds the last frame. After a reallocation -- a resize, a
            // rotated buffer -- the surface holds nothing, the painter was told to
            // repaint everything and did, and uploading only what changed leaves
            // the rest of the window showing whatever the compositor had there.
            // Which is black, and during a live resize it is black that flickers.
            //
            // Here rather than at the call site, because a painter reporting what
            // changed is right and there is nothing for it to do differently --
            // this window is the only thing that knows whether the buffer it is
            // about to present had valid contents to begin with.
            window.present(target, damage == null || !partialRepaint ? List.of(DamageRect.all(frameSize)) : damage);
            // After the present, into the slot `record` just filled: what the
            // GPU path cost, or nothing for a window presenting through its
            // surface.
            frames.presented(window.lastPresent());
            presentedThrough(window.presentation());
            framePresented();
            damage = null;
            if (!everPresented) {
                everPresented = true;
                Startup.mark("first frame presented");
                Startup.summarize();
            }
            if (traced) {
                var done = System.nanoTime();
                // Where a slow frame went. During a resize this is the difference
                // between "the toolkit is slow" and "the platform is".
                // Paint is split three ways because the split is what said where
                // a frame's time actually goes: attaching the context, the
                // painter's own work, and `end` waiting for Blend2D's workers.
                LOG.trace(
                        "frame {} in {}us: buffer {}, paint {} (begin {}, draw {}, end {})," + " present {}",
                        frameSize,
                        (done - started) / 1_000,
                        (allocated - started) / 1_000,
                        (painted - allocated) / 1_000,
                        (built - allocated) / 1_000,
                        (drawn - built) / 1_000,
                        (painted - drawn) / 1_000,
                        (done - painted) / 1_000);
            }
        } catch (RuntimeException e) {
            // A window can be resized between the size being read above and the
            // frame reaching the platform -- which during a drag is common, not
            // exotic. The backend refuses a frame that no longer matches its
            // surface, and rightly: a mismatched blit is corruption. But that is
            // a dropped frame, not a failure, and letting it out of here would
            // end the event loop mid-resize.
            var current = window.isOpen() ? window.physicalSize() : frameSize;
            if (!current.equals(frameSize)) {
                LOG.trace("dropped a {} frame: the window became {} while it was painted", frameSize, current);
                // A frame nobody saw. Banked by the next one, which is the frame
                // whose interval contains the gap this left — and it is asked
                // for on the line below, so there will be one.
                refusedFrames++;
                repaint();
                return;
            }
            throw e;
        }
    }

    void handleResize(LogicalSize size) {
        LOG.trace("window resized to {} -> {}", size, window.physicalSize());
        // The buffer is NOT dropped here. paint() reallocates when the size no
        // longer matches, which is the same test one step later -- and dropping
        // it eagerly means a multi-megabyte allocation for every resize event a
        // compositor sends, which during a drag is per pointer motion.
        if (!outOfNormal()) {
            normalSize = size;
        }
        launcherResize.accept(size);
        resizeHandler.accept(size);
        repaint();
    }

    void handleMoved(LogicalPoint position) {
        LOG.trace("window moved to {}", position);
        // No repaint. The frame on screen is still the right one -- see
        // [#onMove].
        if (!outOfNormal() && placeable) {
            normalPosition = position;
        }
        launcherMove.accept(position);
        moveHandler.accept(position);
    }

    void handleScaleChange(DisplayScale scale) {
        LOG.info("window moved to a {} display -> {}", scale, window.physicalSize());
        scaleHandler.accept(scale);
        repaint();
    }

    /// See [#inputWatcher].
    private @Nullable InputWatcher inputWatcher;

    /// Input this window's router will not deliver, for whoever needs it anyway.
    ///
    /// There is one caller and one reason: a [Popup] is dismissed by a press
    /// outside it or by `Escape`, and neither reaches a widget — the press
    /// usually lands on nothing, and `Escape` belongs to no control in
    /// particular. Package-private, because "see every press before anything
    /// else does" is not a thing an application should be handed.
    void inputWatcher(InputWatcher watcher) {
        this.inputWatcher = watcher;
    }

    /// See [#inputWatcher(InputWatcher)].
    interface InputWatcher {

        /// A pointer button went down somewhere in this window.
        ///
        /// The button and the position, because the two things watching this want
        /// different halves: light dismissal only needs to know *that* a press
        /// happened, and a context menu needs to know it was the secondary button
        /// and where it landed.
        ///
        /// @return true when the press has been dealt with — a context menu
        ///         opening takes it, so the press does not also travel to whatever
        ///         it landed on
        boolean pressed(dev.goldberry.input.event.PointerEvent.@Nullable Button button, float x, float y);

        /// A key went down somewhere in this window.
        ///
        /// Returning `true` **takes** the key: this window's own router does not
        /// see it. That is what makes a menu keyboard-operable without the
        /// platform having moved focus into it — arrows and `Enter` reach the
        /// popup's router rather than moving the selection in the window
        /// underneath, which is what they would otherwise do while a menu is
        /// open.
        ///
        /// @return true when the key has been dealt with
        boolean keyPressed(
                dev.goldberry.input.key.Key key, dev.goldberry.input.key.Modifiers modifiers, boolean repeat);

        /// The pointer left this window — or the platform says it did.
        ///
        /// Returning `true` swallows it, and there is one caller and one reason:
        /// **opening a window over the pointer makes X11 report that the pointer
        /// left the window underneath**, which it did not. Delivered, that clears
        /// the hover and the cursor of the very widget a tooltip is describing.
        ///
        /// @return true when the exit is the toolkit's own doing
        default boolean exited() {
            return false;
        }
    }

    /// See [#modifierTaps()].
    private final ModifierTaps modifierTaps = new ModifierTaps();

    /// The taps of a bare modifier key this window recognises.
    ///
    /// Here rather than on the router because the rule is written in **platform
    /// keycodes**: `Key` names no modifier, so `Alt` reaches the router as
    /// `Key.UNKNOWN` and is indistinguishable there from every letter that
    /// arrives as text. This is the last place the distinction exists.
    ///
    /// Package-private for the same reason [#inputWatcher(InputWatcher)] is: an
    /// application registers one through [Host#modifierTap], which is where the
    /// ownership rule that makes it safe for a widget to bind lives.
    ModifierTaps modifierTaps() {
        return modifierTaps;
    }

    /// Where pointer events go.
    ///
    /// Null until an application asks for one. A window with no router does the
    /// hit testing work of nothing at all, which is what a window painting with
    /// a plain `onPaint` callback should cost.
    private dev.goldberry.input.@Nullable PointerRouter router;

    /// Routes this window's pointer events through `router`.
    ///
    /// The window feeds it positions; keeping the hit-test snapshot up to date
    /// after each paint is the caller's job, because only the caller knows what
    /// box tree it painted.
    public Window pointerRouter(dev.goldberry.input.PointerRouter router) {
        this.router = router;
        // The router decides the shape and knows nothing about the platform;
        // this is the one wire between the two.
        router.onCursorChange(window::setCursor);
        // And the other platform effect focus has: an input method is on while
        // something typed-into has the keyboard, and off otherwise.
        router.onTextInputChange(window::textInput);
        router.onCaretAreaChange(window::textInputArea);
        return this;
    }

    /// Sets the shape of the pointer over this window.
    ///
    /// For an application that decides for itself. A window with a
    /// [#pointerRouter] has this set from the widget under the pointer on every
    /// move, so the two do not mix: whichever spoke last wins, and the router
    /// speaks on the next pointer motion.
    public Window cursor(Cursor cursor) {
        window.setCursor(Objects.requireNonNull(cursor, "cursor"));
        return this;
    }

    void handlePointerMoved(float x, float y, int modifiers) {
        if (router != null) {
            router.pointerMoved(x, y, Modifiers.fromSdl(modifiers));
            startDragOut();
            repaintIfRestyled();
        }
    }

    /// The router this window routes through, or null when it has none.
    @Nullable
    PointerRouter routerOrNull() {
        return router;
    }

    /// Repaints when a drag out's report changed what a stylesheet sees.
    void afterDragReport() {
        if (router != null) {
            repaintIfRestyled();
        }
    }

    /// A drag of this application's own was let go over this window, and SDL's
    /// drop target took it too: the `FileDrop` or `TextDrop` of `offer` on its
    /// way is the application's own offer coming back, and nobody hears it.
    void expectOwnDrop(DragOffer offer) {
        expectedEcho = Objects.requireNonNull(offer, "offer");
    }

    /// Starts the drag the router just handed over, if it handed one: as the
    /// platform's, or, where the platform will not, back as an in-app drag.
    ///
    /// Here, after the router has finished with the move, because the start can
    /// last the whole drag: Windows' platform drag returns when it is over.
    private void startDragOut() {
        var routing = Objects.requireNonNull(router, "asked only after the router took a move");
        var taken = routing.takeDragOut();
        if (taken.isEmpty()) {
            return;
        }
        var handOff = taken.get();
        if (!launchDragOut(handOff)) {
            routing.dragOutRefused(handOff);
        }
    }

    /// Asks the backend to take `handOff`, and answers whether it did.
    private boolean launchDragOut(DragHandOff handOff) {
        if (runtime.flight() != null) {
            return false;
        }
        DragOffer offer;
        try {
            // An application's supplier that answers null fails here, as one
            // that throws does.
            offer = Objects.requireNonNull(handOff.out().offer().get(), "a drag's offer answered null");
        } catch (RuntimeException e) {
            LOG.warn("a drag's offer failed; it stays inside the application", e);
            return false;
        }
        if (offer.isEmpty()) {
            return false;
        }
        var picture = offer.picture();
        if (picture == null) {
            picture = window.capture()
                    .flatMap(frame -> DragPictures.ghost(frame, handOff.from(), handOff.grab(), window.scale()))
                    .orElse(null);
        }
        var flight = new DragFlight(runtime, this, handOff, offer);
        expectedEcho = null;
        runtime.flightStarted(flight);
        boolean started;
        try {
            started = window.startDrag(new DragRequest(offer, picture, handOff.pointer()), flight);
        } catch (RuntimeException e) {
            LOG.warn("the platform's drag failed to start; it stays inside the application", e);
            started = false;
        }
        if (started || flight.isEnded()) {
            return true;
        }
        runtime.flightEnded(flight);
        return false;
    }

    /// Whether the drop just assembled is `echo`: every file one it offered,
    /// every line of text one of its texts or links.
    private boolean isEcho(DragOffer echo) {
        if (dropping.isEmpty() && droppingText.isEmpty()) {
            return false;
        }
        var files = new HashSet<>(echo.files());
        for (var path : dropping) {
            if (!files.contains(path.toAbsolutePath().normalize())) {
                return false;
            }
        }
        if (droppingText.isEmpty()) {
            return true;
        }
        var data = OfferedData.of(echo);
        var lines = new HashSet<String>();
        data.text().lines().map(String::strip).forEach(lines::add);
        data.uris().uris().forEach(uri -> lines.add(uri.toString()));
        for (var line : droppingText) {
            if (!lines.contains(line.strip())) {
                return false;
            }
        }
        return true;
    }

    /// Repaints when input changed something a stylesheet reacts to.
    ///
    /// `:hover` moving is the ordinary case, and it happens on pointer motion —
    /// which arrives whether or not anything asked for a frame. Without this
    /// every application would have to remember to ask after every event, and
    /// the one that forgot would have a window whose buttons never light up.
    ///
    /// Coalesced by [#repaint()], so a drag across a row of buttons costs one
    /// frame per frame rather than one per event. Costs nothing when nothing
    /// changed: `takeStylesDirty` clears on read, so the question it answers is
    /// exactly "did a pseudo-class change since the last time anyone asked".
    private void repaintIfRestyled() {
        var routing = Objects.requireNonNull(
                this.router,
                "reached only from input a router took, or its watcher did, and a watcher comes after one");
        if (routing.takeStylesDirty()) {
            repaint();
        }
    }

    void handlePointerPressed(float x, float y, int button, int clickCount, int modifiers) {
        // A press ends whatever keyboard gesture was in progress: `Alt` down,
        // click, `Alt` up is a modified click and not a tap.
        modifierTaps.interrupted();
        // Before the router, and unconditionally: light dismissal needs to know a
        // press happened *anywhere* in this window, and the router cannot say so
        // — it dispatches to the widget under the pointer, and a press on nothing
        // dispatches to nothing, which is precisely the case a menu has to close
        // on.
        if (inputWatcher != null && inputWatcher.pressed(toButton(button), x, y)) {
            repaintIfRestyled();
            return;
        }
        if (router != null) {
            router.pointerPressed(x, y, toButton(button), clickCount, Modifiers.fromSdl(modifiers));
            repaintIfRestyled();
        }
    }

    void handlePointerReleased(float x, float y, int button, int clickCount, int modifiers) {
        if (router != null) {
            router.pointerReleased(x, y, toButton(button), clickCount, Modifiers.fromSdl(modifiers));
            repaintIfRestyled();
        }
    }

    void handlePointerWheel(float x, float y, float deltaX, float deltaY, int ticksX, int ticksY, int modifiers) {
        // `Alt`+wheel is a gesture on three platforms, so the wheel spoils a tap
        // exactly as a press does.
        modifierTaps.interrupted();
        if (router != null) {
            router.pointerWheel(x, y, deltaX, deltaY, ticksX, ticksY, Modifiers.fromSdl(modifiers));
        }
    }

    void handlePointerPinch(PointerEvent.PinchPhase phase, float scale, int modifiers) {
        // A pinch spoils a modifier tap as a wheel does: the key was held for
        // the gesture, not tapped.
        modifierTaps.interrupted();
        if (router != null) {
            router.pointerPinch(phase, scale, Modifiers.fromSdl(modifiers));
        }
    }

    /// Whether this window has the keyboard, as the platform last said.
    private boolean focused;

    /// The platform's last word on whether this window is maximized — see
    /// [#isMaximized].
    private boolean maximized;

    /// Whether this window has the keyboard focus.
    ///
    /// A fact about the platform rather than about the widget tree: the element
    /// the *router* has focused is a different question, and a window that is not
    /// focused still has one.
    public boolean isFocused() {
        return focused;
    }

    /// Whether the window is maximized **as the platform last reported it**.
    ///
    /// Not "whether [#maximize] was called", and that is the decision rather than
    /// an implementation detail. Maximizing is a request a window
    /// manager may refuse, delay or grant in part — a tiling compositor has its
    /// own idea — so a flag set on the way out would be a lie the moment one did.
    /// This answers what `SDL_EVENT_WINDOW_MAXIMIZED` and `…_RESTORED` last said,
    /// which is also what makes the interesting half work: an application can
    /// find out that *the user* maximized it, which is what a "remember my window
    /// size" preference actually needs.
    ///
    /// The cost is stated: between [#maximize] and the event, this still answers
    /// `false`. That is a window that has been asked and has not yet agreed, and
    /// there is no third answer that is true.
    public boolean isMaximized() {
        return maximized;
    }

    /// Asks the window manager to maximize the window.
    ///
    /// A request; see [#isMaximized] for what comes back and when.
    public void maximize() {
        if (window.isOpen()) {
            window.setMaximized(true);
        }
    }

    /// Asks for the window's ordinary size back — [#maximize]'s undo.
    ///
    /// Also un-minimizes, because that is what SDL's `RESTORED` means and there
    /// is no separate ask.
    public void restore() {
        if (window.isOpen()) {
            window.setMaximized(false);
        }
    }

    void handleMaximizedChanged(boolean value) {
        maximized = value;
        openingMaximized = false;
    }

    /// The platform's last word on whether this window fills its display — see
    /// [#isFullscreen].
    private boolean fullscreen;

    /// Everything following [#isFullscreen], a list for [#dropListeners]' reason:
    /// a video player and the application's own toolbar can both care.
    private final List<Consumer<Boolean>> fullscreenListeners = new ArrayList<>();

    /// Whether the window fills its display **as the platform last reported it**.
    ///
    /// [#isMaximized]'s rule, for the same reason: going fullscreen is a request
    /// a window manager may refuse, and on macOS it is an animated move to a
    /// Space of its own that lands several frames after the ask. Between
    /// [#setFullscreen] and the event this still answers what it did before. It
    /// also answers `true` when **the user** made the window fullscreen with the
    /// platform's own button, which no tracking of this process's calls could.
    public boolean isFullscreen() {
        return fullscreen;
    }

    /// Asks the platform to make the window fill its display, or to make it a
    /// window again.
    ///
    /// A request; see [#isFullscreen] for what comes back and when. Borderless on
    /// the desktop's own display mode, never an exclusive mode change. Does
    /// nothing once the window is closed.
    ///
    /// Asked before the first frame, while the window is still hidden, it is
    /// kept and applied as the window appears, and reported then: an
    /// application may open straight into fullscreen by asking at start-up.
    ///
    /// ```java
    /// window.setFullscreen(!window.isFullscreen());
    /// ```
    ///
    /// @param fullscreen true to fill the display, false for a window again
    public void setFullscreen(boolean fullscreen) {
        if (window.isOpen()) {
            window.setFullscreen(fullscreen);
        }
    }

    /// Called with the new state each time the window comes to fill its display
    /// or stops, whoever asked; on the UI thread.
    ///
    /// Told only of a **change**: a platform that reports the state it is already
    /// in (SDL on some drivers, after a display change) tells nobody. Close the
    /// subscription to stop listening.
    ///
    /// ```java
    /// window.onFullscreenChanged(full -> toolbar.setVisible(!full));
    /// ```
    public Subscription onFullscreenChanged(Consumer<Boolean> listener) {
        Objects.requireNonNull(listener, "listener");
        fullscreenListeners.add(listener);
        return () -> fullscreenListeners.remove(listener);
    }

    void handleFullscreenChanged(boolean value) {
        if (fullscreen == value) {
            return;
        }
        fullscreen = value;
        // Over a copy: a listener that reacts by closing its own subscription, as
        // a player leaving fullscreen does, must not be a
        // `ConcurrentModificationException`.
        for (var listener : List.copyOf(fullscreenListeners)) {
            listener.accept(value);
        }
        // What fills the screen changed shape even when the size event that
        // follows says nothing new (a window already as big as its display).
        repaint();
    }

    /// Told by the runtime that the desktop's setting changed. One per window,
    /// because the backend sends one per window.
    private java.util.function.@Nullable Consumer<SystemTheme> systemThemeHandler;

    /// One file of a drop landed. Collected; nothing is raised until the gesture
    /// ends — see [#onFileDrop].
    void handleFileDropped(String path, float x, float y) {
        dropX = x;
        dropY = y;
        try {
            dropping.add(Path.of(path));
        } catch (InvalidPathException e) {
            // A name this file system will not accept -- a NUL byte, a Windows
            // reserved character on a path that came from elsewhere. Skipped
            // rather than thrown: the rest of the drop is still usable, and a
            // gesture taken down by one bad name is worse than a short list.
            LOG.warn("a dropped file's name is not a path on this system and was skipped: {}", path, e);
        }
    }

    /// One line of dropped text landed. Collected like a file, and for the same
    /// reason: SDL sends one of these per line — see [#onTextDrop].
    void handleTextDropped(String text, float x, float y) {
        dropX = x;
        dropY = y;
        if (text.isEmpty()) {
            // SDL's tokeniser skips empty tokens, so this is a platform that sent
            // one anyway. An empty line is not something to tell a listener about
            // and it must not make an otherwise empty gesture raise.
            return;
        }
        droppingText.add(text);
    }

    /// The gesture ended. Raises one [FileDrop] and/or one
    /// [dev.goldberry.input.drop.TextDrop] if anything arrived,
    /// and clears the gesture either way.
    ///
    /// One completion for both kinds, because the platform has one: SDL's
    /// `SDL_EVENT_DROP_COMPLETE` ends the gesture whatever it carried.
    void handleDropCompleted(float x, float y) {
        var echo = expectedEcho;
        if (echo != null) {
            expectedEcho = null;
            if (isEcho(echo)) {
                // The application's own drag, let go over its own window, where
                // it already landed as an in-app drop.
                LOG.debug("the drop of this application's own drag out was swallowed");
                dropping.clear();
                droppingText.clear();
                return;
            }
        }
        if (dropping.isEmpty() && droppingText.isEmpty()) {
            // A drag that crossed the window and left, or a drop of something
            // that is neither a file nor text. There is nothing to tell anyone
            // about.
            return;
        }
        // The position from the end of the gesture when the platform gave one:
        // some report coordinates on every event of a drop and some only on the
        // position events, so the last non-zero answer wins.
        var at = new LogicalPoint(x == 0 && y == 0 ? dropX : x, y == 0 && x == 0 ? dropY : y);
        if (!dropping.isEmpty()) {
            var drop = new FileDrop(List.copyOf(dropping), at);
            dropping.clear();
            LOG.debug("{} file(s) dropped at {}", drop.count(), at);
            // Copied, so a listener that unsubscribes itself from inside its own
            // handler does not disturb the walk.
            for (var listener : List.copyOf(dropListeners)) {
                listener.accept(drop);
            }
        }
        if (!droppingText.isEmpty()) {
            var drop = new TextDrop(List.copyOf(droppingText), at);
            droppingText.clear();
            LOG.debug("{} line(s) of text dropped at {}", drop.count(), at);
            for (var listener : List.copyOf(textDropListeners)) {
                listener.accept(drop);
            }
        }
    }

    void handleSystemThemeChanged(SystemTheme theme) {
        if (systemThemeHandler != null) {
            systemThemeHandler.accept(theme);
        }
    }

    void handleFocusChanged(boolean value) {
        var changed = focused != value;
        focused = value;
        // The `Alt` that reached the compositor's window switcher comes back as a
        // release this window never saw the press of. Firing on it would open a
        // menu on the way *back* from another application.
        modifierTaps.interrupted();
        if (changed) {
            // Over a copy, for `handleFullscreenChanged`'s reason.
            for (var listener : List.copyOf(focusListeners)) {
                listener.accept(value);
            }
        }
    }

    /// Everything following [#isFocused], for [#fullscreenListeners]' reason.
    private final List<Consumer<Boolean>> focusListeners = new ArrayList<>();

    /// Called with the new state each time this window gains or loses the
    /// keyboard focus; on the UI thread.
    ///
    /// Per window, as the platform reports it: opening one of this
    /// application's popups is a loss here and a gain there. A hosted window's
    /// `:window-inactive` already accounts for its own popups, which is usually
    /// what a stylesheet wants instead. Close the subscription to stop.
    ///
    /// ```java
    /// window.onFocusChanged(focused -> ticker.paused(!focused));
    /// ```
    public Subscription onFocusChanged(Consumer<Boolean> listener) {
        Objects.requireNonNull(listener, "listener");
        focusListeners.add(listener);
        return () -> focusListeners.remove(listener);
    }

    /// Whether the window cannot be seen, as the platform last reported it.
    private boolean occluded;

    /// Everything following [#isOccluded].
    private final List<Consumer<Boolean>> occlusionListeners = new ArrayList<>();

    /// Whether the window cannot be seen at all: covered entirely by other
    /// windows, on a Space or a workspace nobody is looking at, hidden or
    /// minimized — **as the platform last reported it**.
    ///
    /// macOS reports occlusion and X11 does under a window manager that sends
    /// visibility events; a platform that never says leaves this `false`,
    /// which is the safe answer. While it is `true` the window asks for no
    /// animation frames: transitions, keyframes and spinners wait, and catch up
    /// to the clock the moment it can be seen. A frame something asks for —
    /// a state change, a new video picture — is still painted.
    public boolean isOccluded() {
        return occluded;
    }

    /// Called with the new state each time the window stops or starts being
    /// visible; on the UI thread. Told only of a change. Close the
    /// subscription to stop.
    ///
    /// ```java
    /// window.onOcclusionChanged(hidden -> feed.paused(hidden));
    /// ```
    public Subscription onOcclusionChanged(Consumer<Boolean> listener) {
        Objects.requireNonNull(listener, "listener");
        occlusionListeners.add(listener);
        return () -> occlusionListeners.remove(listener);
    }

    void handleOcclusionChanged(boolean value) {
        if (occluded == value) {
            return;
        }
        occluded = value;
        for (var listener : List.copyOf(occlusionListeners)) {
            listener.accept(value);
        }
        if (!value) {
            // Seen again: whatever was waiting for it, an animation above all,
            // gets its frame.
            repaint();
        }
    }

    /// The last reading of the machine's power, and when it was taken.
    private PowerState power = PowerState.UNKNOWN;

    private boolean powerRead;

    /// Everything following [#powerState].
    private final List<Consumer<PowerState>> powerListeners = new ArrayList<>();

    /// Where the machine's power comes from, how much battery is left, and
    /// whether the desktop is saving power: the last reading.
    ///
    /// No platform raises an event for any of it, so a hosted window reads it
    /// again every [#POWER_POLL] and tells [#onPowerChanged] what changed.
    /// While [PowerState#saving()] is on, the window holds its animation frames
    /// to [PowerState#SAVING_FRAME_RATE] a second.
    public PowerState powerState() {
        if (!powerRead) {
            power = runtime.backend().powerState();
            powerRead = true;
        }
        return power;
    }

    /// How often a hosted window reads the power again.
    public static final Duration POWER_POLL = Duration.ofSeconds(20);

    /// Called with the new reading each time the power changes — plugged in,
    /// unplugged, a percent of battery gone, a saving mode turned on — as the
    /// next reading finds it; on the UI thread. Close the subscription to stop.
    ///
    /// ```java
    /// window.onPowerChanged(power -> sparkles.setVisible(!power.onBattery()));
    /// ```
    public Subscription onPowerChanged(Consumer<PowerState> listener) {
        Objects.requireNonNull(listener, "listener");
        powerListeners.add(listener);
        return () -> powerListeners.remove(listener);
    }

    /// Reads the power again and tells the listeners when it changed.
    ///
    /// @return whether it changed
    boolean refreshPower() {
        var before = powerState();
        var now = runtime.backend().powerState();
        power = now;
        if (now.equals(before)) {
            return false;
        }
        for (var listener : List.copyOf(powerListeners)) {
            listener.accept(now);
        }
        return true;
    }

    /// How often this window animates while it does not have the focus.
    private final AnimationPacing pacing = new AnimationPacing();

    /// The animation frame cap while the window does not have the focus, in
    /// frames a second, or zero for none — which is the default.
    public double inactiveFrameCap() {
        return pacing.inactiveRate();
    }

    /// Holds this window to at most `hertz` **animation** frames a second while
    /// the focus is in another application, or lifts the cap for zero.
    ///
    /// Off unless set, because a window beside the one being typed in is still
    /// looked at: a video in it is still watched. An application whose motion
    /// is decoration sets a few a second here. Only the frames an animation asks
    /// for are held; a click, a state change or a new video picture is painted
    /// at once. See also [#frameCap(double)], which holds every frame.
    ///
    /// @throws IllegalArgumentException when `hertz` is negative or not finite
    public Window inactiveFrameCap(double hertz) {
        pacing.inactiveRate(hertz);
        return this;
    }

    /// How this window paces its animation frames.
    AnimationPacing pacing() {
        return pacing;
    }

    void handlePointerExited() {
        if (inputWatcher != null && inputWatcher.exited()) {
            return;
        }
        if (router != null) {
            router.pointerExited();
            repaintIfRestyled();
        }
    }

    /// SDL numbers buttons from 1, left first. Anything past the three the
    /// toolkit names is dropped rather than guessed at.
    private static dev.goldberry.input.event.PointerEvent.@Nullable Button toButton(int sdlButton) {
        return switch (sdlButton) {
            case 1 -> dev.goldberry.input.event.PointerEvent.Button.PRIMARY;
            case 2 -> dev.goldberry.input.event.PointerEvent.Button.MIDDLE;
            case 3 -> dev.goldberry.input.event.PointerEvent.Button.SECONDARY;
            default -> null;
        };
    }

    void handleKeyPressed(int keycode, int modifiers, boolean repeat) {
        // Before the watcher and before the router, and told the **raw** keycode:
        // what arms a tap is a modifier going down, and what disarms one is any
        // other key doing so — including the keys a popup swallows.
        modifierTaps.keyPressed(keycode, repeat);
        if (inputWatcher != null
                && inputWatcher.keyPressed(
                        dev.goldberry.input.key.Key.fromSdl(keycode), Modifiers.fromSdl(modifiers), repeat)) {
            repaintIfRestyled();
            return;
        }
        if (router != null) {
            router.keyPressed(
                    dev.goldberry.input.key.Key.fromSdl(keycode),
                    dev.goldberry.input.key.Modifiers.fromSdl(modifiers),
                    repeat);
            repaintIfRestyled();
        }
    }

    void handleKeyReleased(int keycode, int modifiers) {
        // Fired before the release is dispatched, and the release is dispatched
        // either way: a widget that tracks a held modifier — a slider snapping
        // while `Shift` is down — has to see the key come up whether or not the
        // gesture was also a tap.
        modifierTaps.keyReleased(keycode);
        if (router != null) {
            router.keyReleased(
                    dev.goldberry.input.key.Key.fromSdl(keycode), dev.goldberry.input.key.Modifiers.fromSdl(modifiers));
        }
    }

    void handleTextInput(String text) {
        if (router != null) {
            router.textInput(text);
        }
    }

    /// The composition an input method is assembling.
    ///
    /// Routed to the focused node exactly as committed text is, and separately
    /// from it: a preedit is not an edit, and the widget that draws it is the one
    /// that has the caret.
    void handlePreedit(String text, int start, int length) {
        if (router != null) {
            router.preedit(text, start, length);
        }
    }

    void handleCloseRequest() {
        if (closeHandler.getAsBoolean()) {
            close();
        }
    }

    private Window repaintAnd() {
        repaint();
        return this;
    }
}
