package dev.goldberry.render.backend.sdl3;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.frame.FrameCoordinates;
import dev.goldberry.log.Logs;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlVideo;
import dev.goldberry.natives.sdl.SdlWindowHandle;
import dev.goldberry.natives.sdl.desktop.MutterFrame;
import dev.goldberry.natives.sdl.window.SdlFlashOperation;
import dev.goldberry.natives.sdl.window.SdlIconImage;
import dev.goldberry.render.BackendException;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.GpuContent;
import dev.goldberry.render.GpuPlacement;
import dev.goldberry.render.PixelBuffer;
import dev.goldberry.render.PresentTimings;
import dev.goldberry.render.backend.sdl3.pacing.FrameCap;
import dev.goldberry.render.composite.Claim;
import dev.goldberry.render.composite.CompositedWindow;
import dev.goldberry.render.composite.ReadbackSurface;
import dev.goldberry.render.display.Display;
import dev.goldberry.render.dragout.DragRequest;
import dev.goldberry.render.dragout.DragSession;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.render.model.PixelFormat;
import dev.goldberry.render.window.Attention;
import dev.goldberry.render.window.BackendWindow;
import dev.goldberry.render.window.GpuSurface;
import dev.goldberry.render.window.IconImage;
import dev.goldberry.render.window.PresentMode;
import dev.goldberry.render.window.Presentation;
import dev.goldberry.render.window.WindowSpec;

/// An SDL window behind the SPI.
///
/// Not final, and [Sdl3Popup] is the one subclass: a popup **is** an SDL window —
/// it acquires a frame, presents, paces and closes identically, and its events
/// arrive through the same pump under its own id — and the two things it adds are
/// an owner and a position. Sharing the class is also what keeps popups in
/// [Sdl3Backend]'s window map without a second lookup path, so a popup's events
/// find their way home by the code that was already there.
sealed class Sdl3Window implements BackendWindow permits Sdl3Popup {

    private static final Logger LOG = Logs.of(Sdl3Window.class);

    /// Distinguishes "asked, and SDL would not say" from "not asked yet", so a
    /// display that has no refresh rate is not re-queried every pump.
    private static final float UNAVAILABLE = -1f;

    /// How long a window `goldberry.gpu.composite=auto` composited for its GPU
    /// layers stays composited after the last one goes. Leaving costs about six
    /// milliseconds on macOS, a visible hitch
    /// at 120 Hz, and a list scrolling a video in and out of view must not pay
    /// it at every turn.
    static final long COMPOSITE_HOLD_NANOS = 2_000_000_000L;

    private final Sdl3Backend backend;
    private final SdlWindowHandle handle;

    private String title;
    private boolean open = true;
    private boolean framePending;
    private boolean shown;

    /// Only for a decorated X11 client managed by Mutter.
    @Nullable
    MutterFrame decoration;

    boolean hidden;
    boolean fullscreen;

    /// The buffer handed out by the last [#acquireFrame()], so [#present] can
    /// recognise it coming back and skip the copy.
    private @Nullable PixelBuffer acquired;
    /// The last loan presented successfully. Its pixels may already be unmapped.
    private @Nullable PixelBuffer previousLoan;

    /// 0 = not asked yet, [#UNAVAILABLE] = asked and refused. See [#refreshRate()].
    private float refreshRate;

    /// The sizes the last reported resize carried. See [#resizedTo].
    private @Nullable LogicalSize reportedSize;
    private @Nullable PhysicalSize reportedPhysicalSize;

    /// When the outstanding frame request arrived, in `System.nanoTime` units.
    /// Meaningless unless [#framePending]. See [#lateFrames()].
    private long framePendingSince;

    /// Refreshes that went by with a frame wanted and undelivered — see
    /// [#lateFrames()].
    private long lateFrames;

    /// The position the last reported move carried. See [#movedTo].
    private @Nullable LogicalPoint reportedPosition;

    /// The floor last asked for, so [#minimumSize] needs no second native call.
    private LogicalSize minimumSize = WindowSpec.NO_MINIMUM;

    /// The compositor's hold on this window while it presents through the GPU,
    /// and null while it presents through its window surface.
    private @Nullable CompositedWindow composited;

    /// The present mode asked for, kept while the window cannot have it: what a
    /// claim applies. `goldberry.backend.vsync=false` makes it
    /// [PresentMode#MAILBOX] at launch.
    private PresentMode requestedMode = launchPresentMode();

    /// The present mode in effect: what the swapchain was set to while
    /// composited, and the window surface's own while on the CPU.
    private PresentMode presentMode = surfacePresentMode();

    /// This window's own frame cap, which the backend asks before handing it a
    /// frame.
    private final FrameCap cap = new FrameCap();

    /// Why this window presents on the CPU whatever the policy says, once
    /// something has decided it must: a claim refused, a present that failed, a
    /// page embedded in it. Null while it may still be composited.
    private @Nullable String cpuOnly;

    /// The GPU layers on screen after the last frame painted, which the next
    /// composited present draws.
    private List<GpuPlacement> layers = List.of();

    /// When the last frame that showed a GPU layer was painted, in
    /// `System.nanoTime` units, or [Long#MIN_VALUE] for never: what `auto`
    /// composites by.
    private long layersShownAt = Long.MIN_VALUE;

    /// The compositor's read-back surface for this window, made the first time
    /// the window is asked for a surface while on the CPU, and closed with it.
    private @Nullable ReadbackSurface readback;

    /// What [#gpuSurface] answers while composited.
    private final GpuSurface.Composited compositedSurface = this::placed;

    /// What [#gpuSurface] answers while on the CPU: the compositor's read-back
    /// surface, told which layers were shown so `auto` can composite for them.
    private final GpuSurface.ReadBack readBackSurface = new GpuSurface.ReadBack() {
        @Override
        public Optional<PixelBuffer> render(GpuContent content, PhysicalSize size) {
            var surface = readback;
            return surface == null ? Optional.empty() : surface.render(content, size);
        }

        @Override
        public void placed(List<GpuPlacement> shown) {
            Sdl3Window.this.placed(shown);
            var surface = readback;
            if (surface != null) {
                surface.placed(shown);
            }
        }
    };

    /// The handle, for a subclass that has to make its own SDL calls.
    final SdlWindowHandle handle() {
        return handle;
    }

    /// The backend, for the same reason.
    final Sdl3Backend backend() {
        return backend;
    }

    Sdl3Window(Sdl3Backend backend, SdlWindowHandle handle, String title) {
        this.backend = backend;
        this.handle = handle;
        this.title = title;
    }

    @Override
    public LogicalSize size() {
        return windowUnits();
    }

    private LogicalSize windowUnits() {
        backend.requireUiThread();
        var size = video().windowSize(handle);
        return new LogicalSize(size.width(), size.height());
    }

    final FrameCoordinates coordinates() {
        return FrameCoordinates.of(windowUnits(), physicalSize(), scale());
    }

    @Override
    public PhysicalSize physicalSize() {
        backend.requireUiThread();
        // SDL's own number, not size() times scale(). On a fractional scale the
        // compositor's answer can differ by a pixel from anything computed, and
        // the frame has to match what will actually be presented into.
        var size = video().windowSizeInPixels(handle);
        return new PhysicalSize(size.width(), size.height());
    }

    @Override
    public java.util.Optional<dev.goldberry.render.window.NativeHandle> nativeHandle() {
        backend.requireUiThread();
        return video().nativeHandle(handle).map(Sdl3Window::translate);
    }

    /// SDL's word for a native handle, in the toolkit's.
    ///
    /// An exhaustive switch rather than an ordinal: the two enums are separate
    /// types on purpose, and this is the line that fails to compile when a window
    /// system is added to one and not the other.
    private static dev.goldberry.render.window.NativeHandle translate(
            dev.goldberry.natives.sdl.window.NativeWindowHandle handle) {
        var kind = switch (handle.kind()) {
            case X11 -> dev.goldberry.render.window.NativeHandle.Kind.X11;
            case WIN32 -> dev.goldberry.render.window.NativeHandle.Kind.WIN32;
            case COCOA -> dev.goldberry.render.window.NativeHandle.Kind.COCOA;
        };
        return new dev.goldberry.render.window.NativeHandle(kind, handle.value());
    }

    /// On X11, the platform's drag through XDND, and on Wayland through a
    /// `wl_data_source` dragged with SDL's data device; elsewhere refused until
    /// that platform's source is written, so the drag stays inside the
    /// application.
    @Override
    public boolean startDrag(DragRequest request, DragSession session) {
        backend.requireUiThread();
        return open && backend.startDrag(this, request, session);
    }

    @Override
    public DisplayScale scale() {
        backend.requireUiThread();
        return new DisplayScale(video().displayScale(handle));
    }

    /// SDL keeps one window surface and hands the same one back until the window
    /// is resized, so what was painted last frame is still there.
    ///
    /// True on both branches of `SDL_GetWindowSurface`: where the platform lends
    /// mapped memory it is the platform's own surface, and where SDL falls back
    /// to a heap buffer and copies into a texture on present (its Wayland driver)
    /// that heap buffer is equally persistent. What SDL does *after*
    /// present does not disturb it.
    ///
    /// A resize invalidates it, and the caller notices by the size changing
    /// rather than by anything said here.
    @Override
    public boolean retainsFrameContents() {
        return true;
    }

    @Override
    public boolean retainsFrameContents(PixelBuffer previous, PixelBuffer current) {
        if (composited == null) {
            return BackendWindow.super.retainsFrameContents(previous, current);
        }
        return previous == previousLoan
                && current == acquired
                && previous.size().equals(current.size());
    }

    /// The window surface, while this window presents through it. While it is
    /// composited, the compositor's own frame where it paints in place, in
    /// memory the GPU copies from, and otherwise empty: the frame loop then
    /// paints into a buffer of its own, which it keeps between frames. Either
    /// way the pixels survive between frames at one size.
    ///
    /// Where a window enters the composited mode, because this is the one call
    /// made before a frame is painted: the surface is given up and the window
    /// claimed before anything is drawn into either.
    @Override
    public Optional<PixelBuffer> acquireFrame() {
        backend.requireUiThread();
        requireOpen();
        var wanted = backend.wantsComposited(this);
        if (composited == null && cpuOnly == null && wanted) {
            enterComposited();
        } else if (composited != null && !wanted) {
            // `auto`, and the last GPU layer went long enough ago: back to the
            // surface, and free to come back when a layer does.
            LOG.debug(
                    "\"{}\" leaves the GPU: it has shown no GPU layer for {} s",
                    title,
                    COMPOSITE_HOLD_NANOS / 1_000_000_000L);
            leaveComposited(null);
        }
        acquired = null;
        var gpu = composited;
        if (gpu != null) {
            var size = physicalSize();
            if (size.isEmpty()) {
                return Optional.empty();
            }
            try {
                var loan = gpu.lendFrame(size);
                acquired = loan.orElse(null);
                return loan;
            } catch (RuntimeException e) {
                LOG.warn("the GPU failed lending \"{}\" a frame: it presents on the CPU from now on", title, e);
                leaveComposited("its GPU frame could not be lent: " + e.getMessage());
            }
        }
        try {
            var surface = video().acquireSurface(handle);
            acquired = new PixelBuffer(
                    new PhysicalSize(surface.width(), surface.height()),
                    PixelFormat.BGRA32_PREMULTIPLIED,
                    surface.stride(),
                    surface.pixels());
            return Optional.of(acquired);
        } catch (SdlException e) {
            // A surface SDL will not give us is not a failure: the caller
            // allocates its own and present() copies, which is the path every
            // other backend takes anyway.
            acquired = null;
            return Optional.empty();
        }
    }

    @Override
    public void present(PixelBuffer frame, List<DamageRect> damage) {
        backend.requireUiThread();
        requireOpen();
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(damage, "damage");

        var expected = physicalSize();
        if (!frame.size().equals(expected)) {
            throw new IllegalArgumentException("frame is " + frame.size() + " but the window is " + expected
                    + ". The frame was rasterized against a stale size.");
        }
        for (var rect : damage) {
            if (!rect.fitsWithin(expected)) {
                throw new IllegalArgumentException("damage " + rect + " falls outside the " + expected + " frame");
            }
        }

        if (composited != null) {
            presentComposited(frame, damage, expected);
            return;
        }

        var rects = new int[damage.size() * 4];
        for (var i = 0; i < damage.size(); i++) {
            var rect = damage.get(i);
            rects[i * 4] = rect.x();
            rects[i * 4 + 1] = rect.y();
            rects[i * 4 + 2] = rect.width();
            rects[i * 4 + 3] = rect.height();
        }

        try {
            if (frame == acquired) {
                // Painted straight into SDL's surface. Nothing to copy -- just
                // tell SDL which parts changed.
                video().presentAcquired(handle, new SdlVideo.SdlSize(expected.width(), expected.height()), rects);
            } else {
                video().present(
                                handle,
                                frame.pixels().duplicate(),
                                frame.stride(),
                                new SdlVideo.SdlSize(expected.width(), expected.height()),
                                rects);
            }
        } catch (SdlException e) {
            throw new BackendException("presenting a frame failed", e);
        } finally {
            // SDL's memory is only ours between acquire and present.
            acquired = null;
        }

        // Shown only once there is something to look at. A window mapped before
        // its first frame flashes whatever was in the compositor's buffer.
        if (!shown) {
            shown = true;
            video().showWindow(handle);
        }

        // Deliberately does NOT clear framePending. The request was consumed when
        // its FrameDue was emitted; clearing it here would also discard a request
        // made by the painter *during* this frame, which is how an animation stops
        // after one frame.
    }

    /// The composite drawn again and read back while the window is composited;
    /// the window surface's pixels, which SDL keeps between frames, while it
    /// presents on the CPU.
    @Override
    public Optional<PixelBuffer> capture() {
        backend.requireUiThread();
        requireOpen();
        var gpu = composited;
        if (gpu != null) {
            return gpu.capture();
        }
        if (!shown) {
            return Optional.empty();
        }
        try {
            var surface = video().acquireSurface(handle);
            var size = new PhysicalSize(surface.width(), surface.height());
            var rows = size.height();
            var rowBytes = size.width() * 4;
            var copy = ByteBuffer.allocateDirect(rows * rowBytes);
            var source = surface.pixels();
            for (var y = 0; y < rows; y++) {
                copy.put(y * rowBytes, source, y * surface.stride(), rowBytes);
            }
            return Optional.of(new PixelBuffer(size, PixelFormat.BGRA32_PREMULTIPLIED, rowBytes, copy));
        } catch (SdlException e) {
            LOG.debug("\"{}\" has no surface to capture: {}", title, e.getMessage());
            return Optional.empty();
        }
    }

    /// Hands the frame to the compositor, or, if the GPU fails, leaves the
    /// composited mode for good and presents this same frame on the CPU, whole.
    private void presentComposited(PixelBuffer frame, List<DamageRect> damage, PhysicalSize size) {
        var gpu = composited;
        if (gpu == null) {
            return;
        }
        try {
            gpu.present(frame, damage, layers);
            previousLoan = frame == acquired ? frame : null;
            lastPresent = gpu.lastPresent();
        } catch (RuntimeException e) {
            LOG.warn("the GPU failed presenting \"{}\": it presents on the CPU from now on", title, e);
            PixelBuffer kept;
            try {
                // Upload may already have unmapped the lent frame.
                kept = detached(frame == acquired ? gpu.lendFrame(size).orElseThrow() : frame);
            } catch (RuntimeException lost) {
                LOG.warn("could not recover the GPU frame for \"{}\", repainting on the CPU", title, lost);
                requestFrame();
                return;
            } finally {
                leaveComposited("its GPU present failed: " + e.getMessage());
            }
            try {
                video().present(
                                handle,
                                kept.pixels().duplicate(),
                                kept.stride(),
                                new SdlVideo.SdlSize(size.width(), size.height()),
                                new int[] {0, 0, size.width(), size.height()});
            } catch (SdlException fallback) {
                throw new BackendException("presenting a frame failed", fallback);
            }
        }
        if (!shown) {
            shown = true;
            video().showWindow(handle);
        }
    }

    /// A copy of `frame` in memory of its own, tightly packed.
    static PixelBuffer detached(PixelBuffer frame) {
        var copy = PixelBuffer.allocate(frame.size(), frame.format());
        var row = copy.stride();
        var source = frame.pixels();
        var target = copy.pixels();
        for (var y = 0; y < frame.size().height(); y++) {
            target.put(y * row, source, y * frame.stride(), row);
        }
        return copy;
    }

    /// Gives the window surface up and has the compositor claim the window. A
    /// refusal is remembered, so it is asked once, and the window stays on the
    /// CPU.
    ///
    /// Every window logs where it presents, and why when it is the CPU: the
    /// reason comes from the compositor, which knows whether there was no device
    /// or what the driver said.
    private void enterComposited() {
        var compositor = backend.compositor();
        if (compositor.isEmpty()) {
            cpuOnly = "no GPU compositor on the module path (add goldberry-gpu)";
            return;
        }
        // Before the claim: SDL will not claim a window whose surface is held,
        // since the two cannot both present it. A refused claim loses nothing:
        // the next acquire makes the surface again.
        video().invalidateSurface(handle);
        switch (compositor.get().claim(handle)) {
            case Claim.Claimed(var window) -> {
                composited = window;
                // A swapchain is claimed in VSYNC, whatever the surface did.
                presentMode = PresentMode.VSYNC;
                applyPresentMode();
                // Said at INFO by `Window`, once the first frame has gone
                // through: one tagged line per change, for every backend.
                LOG.debug("\"{}\" claimed for the GPU", title);
            }
            case Claim.Refused(var reason) -> {
                cpuOnly = reason;
                LOG.debug("\"{}\" was refused by the GPU: {}", title, reason);
            }
        }
    }

    /// Gives the window back to its surface: for good when there is a
    /// `reason`, which is why, and until the policy wants it composited again
    /// when there is none.
    private void leaveComposited(@Nullable String reason) {
        cpuOnly = reason;
        var gpu = composited;
        composited = null;
        previousLoan = null;
        acquired = null;
        presentMode = surfacePresentMode();
        layers = List.of();
        lastPresent = PresentTimings.NONE;
        if (gpu != null) {
            try {
                gpu.close();
            } catch (RuntimeException e) {
                LOG.debug("releasing \"{}\" from the GPU failed", title, e);
            }
        }
    }

    /// Keeps this window on the CPU from now on, leaving the composited mode if
    /// it is in it: something it holds cannot be composited.
    void stayOnTheCpu(String reason) {
        backend.requireUiThread();
        if (composited != null) {
            LOG.debug("\"{}\" leaves the GPU for good: {}", title, reason);
        }
        leaveComposited(reason);
    }

    /// The window system says it lost what this window showed: the next
    /// composited present shows the whole frame again, damage or none.
    ///
    /// Only the composited mode needs telling. A present on the CPU already
    /// shows the whole surface, whatever the damage, because SDL draws its
    /// whole texture on every update.
    void exposed() {
        backend.requireUiThread();
        var gpu = composited;
        if (gpu != null) {
            gpu.exposed();
        }
    }

    /// How this window presents now: the GPU driver while it is
    /// composited, and otherwise what put it on the CPU, which is its own reason
    /// when it has one and the policy's when it has none.
    @Override
    public Presentation presentation() {
        backend.requireUiThread();
        var gpu = composited;
        if (gpu != null) {
            return new Presentation.Gpu(gpu.driver());
        }
        return new Presentation.Cpu(cpuOnly != null ? cpuOnly : backend.whyOnTheCpu(this));
    }

    /// Whether this window presents through the GPU now.
    boolean isComposited() {
        return composited != null && open;
    }

    /// How this window shows GPU layers: composited while it
    /// presents through the GPU, read back while it presents on the CPU. Empty
    /// with the GPU off, and with no `:gpu` on the module path.
    @Override
    public Optional<GpuSurface> gpuSurface() {
        backend.requireUiThread();
        if (!open || !backend.usesGpu()) {
            return Optional.empty();
        }
        if (composited != null) {
            return Optional.of(compositedSurface);
        }
        if (readback == null) {
            var compositor = backend.compositor();
            if (compositor.isEmpty()) {
                return Optional.empty();
            }
            readback = compositor.get().readback();
        }
        return Optional.of(readBackSurface);
    }

    /// What the frame just painted showed: kept for the next composited
    /// present, and timed for `auto`.
    private void placed(List<GpuPlacement> shown) {
        layers = List.copyOf(shown);
        if (!shown.isEmpty()) {
            layersShownAt = System.nanoTime();
        }
    }

    /// Whether this window has shown a GPU layer within
    /// [#COMPOSITE_HOLD_NANOS]: what `auto` composites it for.
    boolean showsGpuLayers() {
        return layersShownAt != Long.MIN_VALUE && System.nanoTime() - layersShownAt < COMPOSITE_HOLD_NANOS;
    }

    /// What the last composited present cost, or [PresentTimings#NONE] while
    /// this window presents through its surface.
    @Override
    public PresentTimings lastPresent() {
        return lastPresent;
    }

    private PresentTimings lastPresent = PresentTimings.NONE;

    @Override
    public void requestFrame() {
        backend.requireUiThread();
        requireOpen();
        if (framePending) {
            // Already asked. Pushing a second wakeup would put an event on SDL's
            // queue for every repaint() call in a batch.
            return;
        }
        framePending = true;
        // When it was asked for, which is what makes lateness measurable: the
        // pacer can then tell a frame the loop was too busy to deliver from one
        // nobody had asked for yet.
        framePendingSince = System.nanoTime();

        // Wake the loop. Without this the request sits until the next platform
        // event or the loop's idle heartbeat -- so a repaint asked for from an
        // event handler was drawn up to a second later, and a window being
        // resized showed black where it had not caught up yet.
        backend.wakeup();
    }

    @Override
    public void setCursor(Cursor cursor) {
        backend.requireUiThread();
        if (!open) {
            return;
        }
        backend.setCursor(Objects.requireNonNull(cursor, "cursor"), scale().factor());
    }

    @Override
    public Optional<LogicalPoint> position() {
        backend.requireUiThread();
        if (!open) {
            return Optional.empty();
        }
        var point = video().windowPosition(handle);
        return Optional.of(new LogicalPoint(point.x(), point.y()));
    }

    /// `SDL_SetWindowPosition`, which on Wayland is a refusal: the compositor
    /// places every top-level window itself.
    ///
    /// Rounded to SDL's whole units. Called on a hidden window too, which is
    /// how a window opens where it was asked to rather than jumping there.
    @Override
    public boolean place(LogicalPoint position) {
        Objects.requireNonNull(position, "position");
        backend.requireUiThread();
        requireOpen();
        if (!backend.placesWindows()) {
            return false;
        }
        return video().moveWindow(handle, Math.round(position.x()), Math.round(position.y()));
    }

    /// `SDL_GetDisplayForWindow`, looked up in the backend's list.
    @Override
    public Optional<Display> display() {
        backend.requireUiThread();
        if (!open) {
            return Optional.empty();
        }
        var id = Integer.toUnsignedLong(video().displayForWindow(handle));
        if (id == 0) {
            return Optional.empty();
        }
        return backend.displays().stream().filter(display -> display.id() == id).findFirst();
    }

    @Override
    public boolean requestAttention(Attention attention) {
        Objects.requireNonNull(attention, "attention");
        backend.requireUiThread();
        if (!open) {
            return false;
        }
        return video().flashWindow(
                        handle,
                        switch (attention) {
                            case BRIEFLY -> SdlFlashOperation.BRIEFLY;
                            case UNTIL_FOCUSED -> SdlFlashOperation.UNTIL_FOCUSED;
                        });
    }

    @Override
    public boolean cancelAttention() {
        backend.requireUiThread();
        return open && video().flashWindow(handle, SdlFlashOperation.CANCEL);
    }

    /// The window this one belongs to, or null. Read by the backend, which
    /// closes a window's children before SDL destroys them with it.
    private @Nullable Sdl3Window parentWindow;

    @Nullable
    Sdl3Window parentWindow() {
        return parentWindow;
    }

    @Override
    public boolean parent(@Nullable BackendWindow parent) {
        backend.requireUiThread();
        requireOpen();
        Sdl3Window other = null;
        if (parent != null) {
            if (!(parent instanceof Sdl3Window window)
                    || window instanceof Sdl3Popup
                    || window.backend() != backend
                    || !window.isOpen()) {
                throw new IllegalArgumentException("a parent must be an open top-level window of this backend");
            }
            other = window;
        }
        if (!video().setWindowParent(handle, other == null ? null : other.handle())) {
            return false;
        }
        parentWindow = other;
        return true;
    }

    @Override
    public boolean modal(boolean modal) {
        backend.requireUiThread();
        requireOpen();
        return video().setWindowModal(handle, modal);
    }

    @Override
    public boolean raise() {
        backend.requireUiThread();
        return open && video().raiseWindow(handle);
    }

    @Override
    public Optional<LogicalRect> workArea() {
        backend.requireUiThread();
        if (!open) {
            return Optional.empty();
        }
        return video().windowUsableBounds(handle)
                .map(rect -> LogicalRect.of(rect.x(), rect.y(), rect.width(), rect.height()));
    }

    /// Starts or stops SDL's text input for this window.
    ///
    /// SDL keeps the state itself, so this does not track it — but it does skip
    /// the call when nothing would change, because on the platforms where
    /// starting text input raises a keyboard, doing it again is a visible event
    /// rather than a no-op.
    ///
    /// A window that has been closed is ignored rather than refused: focus
    /// leaving a field during teardown is the ordinary way this is reached, and
    /// the window it would have told is already gone.
    @Override
    public void textInput(boolean active) {
        backend.requireUiThread();
        if (!isOpen()) {
            return;
        }
        if (video().textInputActive(handle) == active) {
            return;
        }
        if (active) {
            video().startTextInput(handle);
        } else {
            video().stopTextInput(handle);
        }
    }

    /// [BackendWindow#textInputArea] through `SDL_SetTextInputArea`.
    ///
    /// Rounded to whole logical pixels because SDL's `SDL_Rect` is integral, and
    /// **outward** rather than to nearest: an area a pixel short can let a
    /// candidate window overlap the line it is about to replace, and a pixel of
    /// extra clearance costs nothing.
    @Override
    public void textInputArea(@Nullable LogicalRect area, double cursor) {
        backend.requireUiThread();
        if (!isOpen()) {
            return;
        }
        if (area == null) {
            video().clearTextInputArea(handle);
            return;
        }
        var x = (int) Math.floor(area.left());
        var y = (int) Math.floor(area.top());
        var right = (int) Math.ceil(area.right());
        var bottom = (int) Math.ceil(area.bottom());
        video().setTextInputArea(handle, x, y, right - x, bottom - y, (int) Math.round(cursor));
    }

    @Override
    public void setTitle(String title) {
        backend.requireUiThread();
        requireOpen();
        this.title = Objects.requireNonNull(title, "title");
        video().setWindowTitle(handle, title);
    }

    /// The size SDL is handed as the icon's base, which is the size it treats as
    /// 100% display scale and the **only** size X11's path reads.
    ///
    /// 48, and not the 32 a Windows taskbar draws at 100%. X11 reads the base
    /// alone and a dock scales it, so 48 is the size a scaled-up 32 would blur
    /// at. On Windows and Wayland the alternates cover the rest.
    static final int BASE_ICON_SIZE = 48;

    @Override
    public boolean setIcon(List<IconImage> images) {
        backend.requireUiThread();
        requireOpen();
        Objects.requireNonNull(images, "images");
        if (images.isEmpty()) {
            throw new IllegalArgumentException("an icon needs at least one image");
        }
        var ordered = baseFirst(images).stream()
                .map(image -> new SdlIconImage(
                        image.pixels(), image.size().width(), image.size().height()))
                .toList();
        var taken = video().setWindowIcon(handle, ordered);
        if (!taken) {
            LOG.debug("the platform took no window icon; it shows its own");
        }
        return taken;
    }

    /// `images`, with the one SDL should treat as its base moved to the front:
    /// the smallest at least [#BASE_ICON_SIZE] wide, or the largest when none is.
    ///
    /// `images` is not empty: [#setIcon] refuses an empty list before asking.
    static List<IconImage> baseFirst(List<IconImage> images) {
        IconImage base = null;
        for (var image : images) {
            var width = image.size().width();
            if (base == null) {
                base = image;
                continue;
            }
            var current = base.size().width();
            var fits = width >= BASE_ICON_SIZE;
            var currentFits = current >= BASE_ICON_SIZE;
            if ((fits && (!currentFits || width < current)) || (!fits && !currentFits && width > current)) {
                base = image;
            }
        }
        var ordered = new ArrayList<IconImage>(images.size());
        ordered.add(Objects.requireNonNull(base, "an icon has at least one image, so one of them is the base"));
        for (var image : images) {
            if (image != base) {
                ordered.add(image);
            }
        }
        return ordered;
    }

    /// Hands the floor to the window manager, which is what enforces it.
    ///
    /// Rounded **up**, not to nearest: a minimum of 320.4 that the manager
    /// rounded down to 320 would be a floor the application asked for and did not
    /// get, and half a logical pixel of extra window is invisible where a layout
    /// that cannot fit is not.
    ///
    /// SDL takes logical pixels here exactly as it does for the size, so there is
    /// no scale conversion — the same reason `Sdl3Backend.createWindow` does none.
    @Override
    public void setMinimumSize(LogicalSize minimum) {
        backend.requireUiThread();
        requireOpen();
        this.minimumSize = Objects.requireNonNull(minimum, "minimum");
        video().setWindowMinimumSize(handle, (int) Math.ceil(minimum.width()), (int) Math.ceil(minimum.height()));
    }

    @Override
    public LogicalSize minimumSize() {
        backend.requireUiThread();
        return minimumSize;
    }

    /// `SDL_SetWindowSize`, which is a request on every platform SDL runs on:
    /// the compositor answers with a `SDL_EVENT_WINDOW_RESIZED` when it has
    /// decided, and [#size()] reads what it decided. Rounded rather than
    /// ceilinged, unlike the minimum: a size is a target and a floor is a
    /// promise, and a promise is kept by rounding away from the breach.
    @Override
    public void resize(LogicalSize size) {
        Objects.requireNonNull(size, "size");
        backend.requireUiThread();
        requireOpen();
        if (size.width() <= 0 || size.height() <= 0) {
            throw new IllegalArgumentException("a window needs a positive size, and " + size + " has none");
        }
        video().setWindowSize(handle, Math.round(size.width()), Math.round(size.height()));
    }

    /// Asks the window manager, and records nothing.
    ///
    /// The state this produces comes back as `SDL_EVENT_WINDOW_MAXIMIZED` or
    /// `SDL_EVENT_WINDOW_RESTORED`, which is the only thing that knows whether
    /// the manager agreed.
    @Override
    public void setMaximized(boolean maximized) {
        backend.requireUiThread();
        requireOpen();
        if (maximized) {
            video().maximizeWindow(handle);
        } else {
            video().restoreWindow(handle);
        }
    }

    /// `SDL_SetWindowFullscreen`, and records nothing.
    ///
    /// No display mode is set first, so SDL uses borderless fullscreen on the
    /// desktop's own mode. The state comes back as
    /// `SDL_EVENT_WINDOW_ENTER_FULLSCREEN` or `…_LEAVE_FULLSCREEN`.
    @Override
    public void setFullscreen(boolean fullscreen) {
        backend.requireUiThread();
        requireOpen();
        video().setWindowFullscreen(handle, fullscreen);
    }

    @Override
    public String title() {
        backend.requireUiThread();
        return title;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void close() {
        if (!open) {
            return;
        }
        backend.requireUiThread();
        open = false;
        framePending = false;
        // First, and not tidiness. SDL destroys a window's popups with it, so
        // after this call their handles are dangling and their ids are free for
        // reuse — while `windowsById` still holds them. The event loop runs until
        // `windows()` is empty, so an orphaned popup is a process that will not
        // exit.
        backend.closePopupsOf(this);
        // The windows that belong to this one, for the same reason: SDL
        // destroys a parent's children with it.
        backend.closeChildrenOf(this);
        // And any page embedded in this window, for the same reason: an embedded
        // page is a child X window, and the server destroys a window's children
        // with it — so one torn down afterwards is GTK unwinding a window that is
        // already gone.
        backend.closeEmbeddedPagesOf(this);
        // The swapchain before the window it belongs to.
        leaveComposited("closed");
        var surface = readback;
        readback = null;
        if (surface != null) {
            surface.close();
        }
        backend.forget(this);
        video().destroyWindow(handle);
    }

    @Override
    public PresentMode requestPresentMode(PresentMode mode) {
        backend.requireUiThread();
        requestedMode = Objects.requireNonNull(mode, "mode");
        applyPresentMode();
        return presentMode;
    }

    @Override
    public PresentMode presentMode() {
        return presentMode;
    }

    @Override
    public void frameCap(double hertz) {
        backend.requireUiThread();
        cap.rate(hertz);
    }

    @Override
    public double frameCap() {
        return cap.rate();
    }

    /// The window's own cap, for the backend's frame loop.
    FrameCap cap() {
        return cap;
    }

    /// Sets the swapchain to the requested mode, or the nearest of its
    /// fallbacks the window has, while composited. On the CPU the window
    /// surface presents as it was set up to at launch, and the request waits.
    private void applyPresentMode() {
        var gpu = composited;
        if (gpu == null) {
            presentMode = surfacePresentMode();
            return;
        }
        for (var mode : requestedMode.fallbacks()) {
            if (mode == presentMode && gpu.supports(mode)) {
                return;
            }
            if (!gpu.supports(mode)) {
                continue;
            }
            try {
                gpu.presentMode(mode);
                presentMode = mode;
                if (mode != requestedMode) {
                    LOG.debug("\"{}\" presents in {}, having no {}", title, mode, requestedMode);
                }
                return;
            } catch (RuntimeException e) {
                LOG.debug("\"{}\" was refused {}", title, mode, e);
            }
        }
    }

    /// What `goldberry.backend.vsync` asks of a window at launch.
    private static PresentMode launchPresentMode() {
        return pacedAtLaunch() ? PresentMode.VSYNC : PresentMode.MAILBOX;
    }

    /// How the window surface presents, which is set once, before SDL starts:
    /// paced to the display, or not when `goldberry.backend.vsync=false`.
    private static PresentMode surfacePresentMode() {
        return pacedAtLaunch() ? PresentMode.VSYNC : PresentMode.IMMEDIATE;
    }

    private static boolean pacedAtLaunch() {
        return Boolean.parseBoolean(System.getProperty(Sdl3Backend.VSYNC_PROPERTY, "true"));
    }

    /// Whether a frame has been asked for and not yet handed out. Read by the
    /// pacer, which must not consume the request while deciding how long to wait.
    boolean isFramePending() {
        return framePending && open;
    }

    /// How many times a second this window's display refreshes, or 0 if the
    /// platform will not say.
    ///
    /// Cached, because it is read once per pump and a native call per pump for a
    /// number that changes only when the window moves monitors is waste. Dropped
    /// by [#forgetRefreshRate()] when it might have changed.
    @Override
    public float refreshRate() {
        if (!open) {
            return 0f;
        }
        if (refreshRate == 0f) {
            try {
                refreshRate = video().refreshRate(handle);
            } catch (SdlException e) {
                // Not fatal, and not worth retrying every pump: an unknowable
                // refresh rate means an unpaced loop, which is what the loop did
                // before it could ask at all.
                LOG.debug("SDL would not report a refresh rate for \"{}\"", title, e);
                refreshRate = UNAVAILABLE;
            }
        }
        return refreshRate == UNAVAILABLE ? 0f : refreshRate;
    }

    /// Forgets the cached refresh rate, so the next [#refreshRate()] asks again.
    ///
    /// Called when the window may have moved to another display — which is what
    /// a scale change usually is, and the case where a 60 Hz pace on a 144 Hz
    /// monitor would otherwise persist for the life of the window.
    void forgetRefreshRate() {
        refreshRate = 0f;
    }

    /// Records a move and says whether it is news.
    ///
    /// SDL reports `WINDOW_MOVED` for every pixel of a title-bar drag, and it
    /// reports it again for a move that put the window back where it already
    /// was. What a move costs above the SPI is a popup re-placement per open
    /// popup, so the same position twice is skipped here rather than there.
    boolean movedTo(LogicalPoint position) {
        if (position.equals(reportedPosition)) {
            return false;
        }
        reportedPosition = position;
        return true;
    }

    /// Records a resize and says whether it is news.
    ///
    /// SDL sends `WINDOW_RESIZED` liberally, and the same one
    /// arrives twice by design: the event watch handles it while the platform is
    /// still inside its resize loop, and the queue hands the copy over when the
    /// loop ends. A resize to the size the window already has costs a layout pass
    /// and a frame and changes nothing, so it is reported once.
    ///
    /// Both sizes are compared. On a fractional scale the logical size can stay
    /// put while the backing store moves by a pixel, and that is a real resize as
    /// far as anything that rasterizes is concerned.
    boolean resizedTo(LogicalSize logical, PhysicalSize physical) {
        if (logical.equals(reportedSize) && physical.equals(reportedPhysicalSize)) {
            return false;
        }
        reportedSize = logical;
        reportedPhysicalSize = physical;
        return true;
    }

    /// When the outstanding frame request arrived, or 0 if none is outstanding.
    long framePendingSince() {
        return framePending && open ? framePendingSince : 0L;
    }

    @Override
    public long lateFrames() {
        return lateFrames;
    }

    /// Adds to the count of refreshes that went by with this window waiting for a
    /// frame. Counted by the backend, which owns the pacer that can say.
    void frameWasLate(int refreshes) {
        if (refreshes > 0) {
            lateFrames += refreshes;
        }
    }

    /// Consumes an outstanding frame request. Coalescing is implicit: the flag is
    /// either set or not, however many times it was asked for.
    boolean takeFrameRequest() {
        if (!framePending || !open) {
            return false;
        }
        framePending = false;
        return true;
    }

    int handleId() {
        return handle.id();
    }

    SdlVideo video() {
        return backend.video();
    }

    private void requireOpen() {
        if (!open) {
            throw new BackendException("the window is closed");
        }
    }
}
