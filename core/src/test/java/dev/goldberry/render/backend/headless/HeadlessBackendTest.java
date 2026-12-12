package dev.goldberry.render.backend.headless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.render.BackendException;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.PixelBuffer;
import dev.goldberry.render.desktop.DisplayPreferences;
import dev.goldberry.render.event.BackendEvent;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.render.model.PixelFormat;
import dev.goldberry.render.popup.PopupSpec;
import dev.goldberry.render.window.WindowSpec;

/// The SPI's rules, enforced against the one backend that needs no platform.
///
/// These are not tests of the headless backend so much as tests of the interface
/// contract: a real backend that breaks one of these breaks the same assertion.
class HeadlessBackendTest {

    /// 150%, not 100%. Every HiDPI bug hides at 100%, so the default fixture is
    /// the scale that would expose one.
    private static final DisplayScale SCALE = new DisplayScale(1.5f);

    private static final WindowSpec SPEC = WindowSpec.of("Goldberry", LogicalSize.of(1280f, 720f));

    private HeadlessBackend backend;

    @BeforeEach
    void createBackend() {
        backend = new HeadlessBackend(SCALE);
    }

    @AfterEach
    void closeBackend() {
        backend.close();
    }

    @Test
    @DisplayName("a window resolves its physical size through the display scale")
    void windowResolvesPhysicalSize() {
        var window = backend.createWindow(SPEC);

        assertEquals(LogicalSize.of(1280f, 720f), window.size());
        assertEquals(new PhysicalSize(1920, 1080), window.physicalSize());
        assertEquals(SCALE, window.scale());
    }

    @Test
    @DisplayName("windows are listed in creation order")
    void listsWindows() {
        var first = backend.createWindow(SPEC);
        var second = backend.createWindow(SPEC);

        assertEquals(List.of(first, second), backend.windows());
    }

    @Test
    @DisplayName("a closed window leaves the list and stays closed")
    void closedWindowIsForgotten() {
        var window = backend.createWindow(SPEC);

        window.close();

        assertFalse(window.isOpen());
        assertEquals(List.of(), backend.windows());
        // Idempotent: shutdown paths close things twice and should not care.
        window.close();
    }

    @Test
    @DisplayName("rejecting a closed or foreign parent keeps the current modal relationship")
    void rejectsInvalidParents() {
        var owner = backend.createWindow(SPEC);
        var child = (HeadlessWindow) backend.createWindow(SPEC);
        assertTrue(child.parent(owner));
        assertTrue(child.modal(true));
        var closed = backend.createWindow(SPEC);
        closed.close();
        assertThrows(IllegalArgumentException.class, () -> child.parent(closed));
        try (var other = new HeadlessBackend()) {
            var foreign = other.createWindow(SPEC);
            assertThrows(IllegalArgumentException.class, () -> child.parent(foreign));
        }
        assertEquals(owner, child.parentWindow().orElseThrow());
        assertTrue(child.isModal());
        owner.close();
        assertFalse(child.isOpen());
    }

    @Test
    @DisplayName("presenting a frame of the wrong size is refused")
    void refusesStaleFrame() {
        var window = backend.createWindow(SPEC);
        var stale = PixelBuffer.allocate(new PhysicalSize(1280, 720), PixelFormat.BGRA32_PREMULTIPLIED);

        // 1280x720 is the LOGICAL size -- the classic mistake, which at 150% is a
        // frame two thirds the size of the window.
        var thrown = assertThrows(IllegalArgumentException.class, () -> window.present(stale, List.of()));

        assertTrue(thrown.getMessage().contains("1920x1080"), thrown::getMessage);
    }

    @Test
    @DisplayName("damage outside the frame is refused")
    void refusesOutOfBoundsDamage() {
        var window = backend.createWindow(SPEC);
        var frame = PixelBuffer.allocate(window.physicalSize(), PixelFormat.BGRA32_PREMULTIPLIED);

        assertThrows(
                IllegalArgumentException.class, () -> window.present(frame, List.of(new DamageRect(0, 0, 1921, 1080))));
    }

    @Test
    @DisplayName("a presented frame is kept, not aliased")
    void keepsFrameContents() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var frame = PixelBuffer.allocate(window.physicalSize(), PixelFormat.BGRA32_PREMULTIPLIED);
        frame.pixels().put(0, (byte) 0x7f);

        window.present(frame, List.of(DamageRect.all(window.physicalSize())));
        // The SPI lends the buffer for the call only; Blend2D reuses it straight
        // away. A backend that kept the reference would report this overwrite.
        frame.pixels().put(0, (byte) 0x00);

        assertEquals((byte) 0x7f, window.lastFrame().orElseThrow().pixels().get(0));
        assertEquals(1, window.presentCount());
    }

    @Test
    @DisplayName("a capture is the presented frame, copied, and nothing before the first present")
    void captures() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        assertTrue(window.capture().isEmpty(), "nothing presented yet");
        var frame = PixelBuffer.allocate(window.physicalSize(), PixelFormat.BGRA32_PREMULTIPLIED);
        frame.pixels().put(4, (byte) 0x42);
        window.present(frame, List.of(DamageRect.all(window.physicalSize())));

        var captured = window.capture().orElseThrow();
        assertEquals(window.physicalSize(), captured.size());
        assertEquals((byte) 0x42, captured.pixels().get(4));
        captured.pixels().put(4, (byte) 0);
        assertEquals((byte) 0x42, window.capture().orElseThrow().pixels().get(4), "a copy each time");
    }

    @Test
    @DisplayName("frame requests coalesce")
    void frameRequestsCoalesce() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);

        window.requestFrame();
        window.requestFrame();
        window.requestFrame();

        assertEquals(1, backend.pendingEventCount(), "asking three times must not draw three times");
        assertTrue(window.isFramePending());
    }

    @Test
    @DisplayName("a frame request is satisfied by its event being delivered")
    void deliveryClearsTheRequest() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.requestFrame();

        backend.pumpEvents(event -> {}, Duration.ZERO);

        assertFalse(window.isFramePending());
        window.requestFrame();
        assertTrue(window.isFramePending(), "a new frame can be requested once the last was delivered");
    }

    @Test
    @DisplayName("a repaint asked for while painting survives the present that follows")
    void repaintDuringPaintSurvives() {
        // The bug this exists for: present() used to clear the pending flag, so a
        // painter that asked for the next frame while drawing this one had its
        // request wiped by the present immediately after. Every animation stopped
        // after exactly one frame, and nothing in the SPI's own tests noticed
        // because they never repainted from inside a frame.
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var painted = new int[1];
        window.requestFrame();

        for (var pump = 0; pump < 3; pump++) {
            backend.pumpEvents(
                    event -> {
                        if (event instanceof BackendEvent.FrameDue frame) {
                            var target = (HeadlessWindow) frame.window();
                            target.present(
                                    PixelBuffer.allocate(target.physicalSize(), PixelFormat.BGRA32_PREMULTIPLIED),
                                    List.of());
                            painted[0]++;
                            target.requestFrame();
                        }
                    },
                    Duration.ZERO);
        }

        assertEquals(3, painted[0], "a self-scheduling repaint must keep producing frames");
    }

    @Test
    @DisplayName("events arrive in order, once each")
    void deliversEventsInOrder() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var seen = new ArrayList<BackendEvent>();

        window.expose();
        window.requestClose();

        var delivered = backend.pumpEvents(seen::add, Duration.ZERO);

        assertEquals(2, delivered);
        assertInstanceOf(BackendEvent.Exposed.class, seen.get(0));
        assertInstanceOf(BackendEvent.CloseRequested.class, seen.get(1));
        assertEquals(0, backend.pumpEvents(seen::add, Duration.ZERO), "events are delivered once");
    }

    @Test
    @DisplayName("windows and popups report each requested size in order, including a subsequent drag")
    void queuedResizes() {
        var owner = (HeadlessWindow) backend.createWindow(SPEC);
        var popup = (HeadlessPopup) backend.createPopup(owner, PopupSpec.of(LogicalPoint.ZERO, SPEC.size()))
                .orElseThrow();
        var first = LogicalSize.of(200, 100);
        var second = LogicalSize.of(300, 150);
        var dragged = LogicalSize.of(350, 175);
        for (var window : List.of(owner, popup)) {
            var seen = new ArrayList<LogicalSize>();
            window.resize(first);
            window.resize(second);
            assertEquals(SPEC.size(), window.size());
            window.resizeTo(dragged);
            assertEquals(dragged, window.size());
            backend.pumpEvents(
                    event -> {
                        var resize = assertInstanceOf(BackendEvent.Resized.class, event);
                        assertEquals(resize.size(), window.size());
                        assertEquals(resize.physicalSize(), window.physicalSize());
                        seen.add(window.size());
                    },
                    Duration.ZERO);
            assertEquals(List.of(first, second, dragged), seen);
            assertEquals(dragged, window.size());
        }
    }

    @Test
    @DisplayName("a posted resize cannot change a window in another session")
    void foreignResize() {
        try (var other = new HeadlessBackend()) {
            var window = other.createWindow(SPEC);
            var size = LogicalSize.of(200, 100);
            backend.post(new BackendEvent.Resized(window, size, window.scale().toPhysical(size)));
            backend.pumpEvents(_ -> {}, Duration.ZERO);
            assertEquals(SPEC.size(), window.size());
        }
    }

    @Test
    @DisplayName("a resize reports both sizes")
    void resizeCarriesBothSizes() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var seen = new ArrayList<BackendEvent>();

        window.resizeTo(LogicalSize.of(800f, 600f));
        backend.pumpEvents(seen::add, Duration.ZERO);

        var resized = assertInstanceOf(BackendEvent.Resized.class, seen.getFirst());
        assertEquals(LogicalSize.of(800f, 600f), resized.size());
        assertEquals(new PhysicalSize(1200, 900), resized.physicalSize());
    }

    /// A window move is not an event any test can produce on the platform, so the
    /// headless backend fabricates it — which is what makes the whole re-clamping
    /// path, and a popup placed again when its window moves, reachable in CI.
    @Test
    @DisplayName("a move reports where the window went, and says nothing when it did not")
    void moveReportsThePosition() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var seen = new ArrayList<BackendEvent>();

        window.moveTo(LogicalPoint.of(320f, 240f));
        backend.pumpEvents(seen::add, Duration.ZERO);

        var moved = assertInstanceOf(BackendEvent.Moved.class, seen.getFirst());
        assertEquals(LogicalPoint.of(320f, 240f), moved.position());
        assertEquals(moved.position(), window.position().orElseThrow(), "and the window agrees with its own event");

        // A move to where it already is, which a compositor sends and which costs
        // a popup re-placement per open popup above the SPI.
        seen.clear();
        window.moveTo(LogicalPoint.of(320f, 240f));
        assertEquals(0, backend.pumpEvents(seen::add, Duration.ZERO), "the same position twice is not news");
    }

    @Test
    @DisplayName("a backend with no display is never late for a frame")
    void headlessIsNeverLate() {
        var window = backend.createWindow(SPEC);

        // Zero is "nothing was measured" here, exactly as `refreshRate` is: there
        // is no display under this backend to be a refresh behind.
        assertEquals(0L, window.lateFrames());
    }

    @Test
    @DisplayName("a scale change keeps the logical size and moves the physical one")
    void scaleChangeKeepsLogicalSize() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        var seen = new ArrayList<BackendEvent>();

        // Dragging the window from a 150% laptop panel to a 100% monitor.
        window.rescaleTo(DisplayScale.ONE);
        backend.pumpEvents(seen::add, Duration.ZERO);

        var rescaled = assertInstanceOf(BackendEvent.ScaleChanged.class, seen.getFirst());
        assertEquals(LogicalSize.of(1280f, 720f), window.size(), "logical layout must not move");
        assertEquals(new PhysicalSize(1280, 720), rescaled.physicalSize());
    }

    @Test
    @DisplayName("a sink that posts does not extend the pump it is inside")
    void selfPostingSinkTerminates() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.expose();

        // Without draining into a batch first, this is an infinite loop.
        var delivered = backend.pumpEvents(event -> window.requestFrame(), Duration.ZERO);

        assertEquals(1, delivered);
        assertEquals(1, backend.pendingEventCount(), "the new event waits for the next pump");
    }

    /// **The half of this test's own name that was never asserted.**
    /// [dev.goldberry.render.event.EventSink]
    /// says the events already delivered stay delivered and *the rest wait for
    /// the next pump*; this asserted the throw and stopped there, and neither
    /// backend kept the rest. Draining into a batch is what made it possible to
    /// lose them — the queue is empty before the first `accept`, so a handler
    /// that failed on the first of two took the second with it, and the second
    /// here is the close request. That is the shape of the loss: the events that
    /// end something are the ones nothing downstream can reconstruct.
    @Test
    @DisplayName("a throwing sink propagates and leaves the rest queued")
    void throwingSinkPropagates() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.expose();
        window.requestClose();

        var seen = new ArrayList<BackendEvent>();
        assertThrows(
                IllegalStateException.class,
                () -> backend.pumpEvents(
                        event -> {
                            seen.add(event);
                            throw new IllegalStateException("handler failed");
                        },
                        Duration.ZERO));

        assertEquals(1, seen.size(), "the pump carried on past a sink that threw");
        assertInstanceOf(BackendEvent.Exposed.class, seen.getFirst());
        assertEquals(1, backend.pendingEventCount(), "the close request went down with the expose");

        // Delivered rather than merely counted, and delivered once.
        var next = new ArrayList<BackendEvent>();
        assertEquals(1, backend.pumpEvents(next::add, Duration.ZERO));
        assertInstanceOf(BackendEvent.CloseRequested.class, next.getFirst());
        // The event that threw is not among them: this sink saw it, and a
        // handler that fails on every delivery would fail on every pump.
        assertEquals(0, backend.pendingEventCount());
    }

    @Test
    @DisplayName("what a failed pump kept is still older than what the failing handler posted")
    void theRemainderKeepsItsPlace() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.expose();
        window.requestClose();

        assertThrows(
                IllegalStateException.class,
                () -> backend.pumpEvents(
                        event -> {
                            // On its way out, as a handler that fails part-way
                            // through a repaint would.
                            window.requestFrame();
                            throw new IllegalStateException("handler failed");
                        },
                        Duration.ZERO));

        var next = new ArrayList<BackendEvent>();
        backend.pumpEvents(next::add, Duration.ZERO);

        assertEquals(2, next.size());
        // Order is the contract's, not the queue's convenience: the close was
        // asked for before the frame was, and a close delivered after the frame
        // it should have cancelled is a frame drawn into a closing window.
        assertInstanceOf(BackendEvent.CloseRequested.class, next.getFirst());
        assertInstanceOf(BackendEvent.FrameDue.class, next.get(1));
    }

    @Test
    @DisplayName("closing a window drops the events queued for it")
    void closedWindowEventsAreDropped() {
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.expose();

        window.close();

        assertEquals(0, backend.pendingEventCount(), "an event for a dead window has nowhere to go");
    }

    @Test
    @Timeout(10)
    @DisplayName("an outstanding frame request never lets the loop sit idle")
    void pendingFrameDoesNotPark() {
        // The bug this exists for cost a second per frame. A repaint asked for
        // from an event handler left the request sitting until the next platform
        // event or the loop's idle heartbeat, so a window being resized lagged a
        // step behind the pointer with black where it had not caught up.
        //
        // Whatever the mechanism -- headless queues the event, sdl3 pushes a
        // wakeup -- the observable rule is the same: a pending frame request must
        // make the next pump return promptly rather than wait out its timeout.
        var window = (HeadlessWindow) backend.createWindow(SPEC);
        window.requestFrame();

        // A pump timeout the test's own cannot contain: a pump that sits it out,
        // which is the bug, fails on the test's timeout, and a prompt one returns
        // however loaded the machine is. No measured duration is compared with a
        // bound.
        var delivered = backend.pumpEvents(event -> {}, Duration.ofSeconds(30));

        assertEquals(1, delivered);
    }

    @Test
    @Timeout(10)
    @DisplayName("pumpEvents returns when the timeout elapses")
    void pumpTimesOut() {
        var start = System.nanoTime();

        var delivered = backend.pumpEvents(event -> {}, Duration.ofMillis(50));

        assertEquals(0, delivered);
        assertTrue(
                System.nanoTime() - start >= Duration.ofMillis(40).toNanos(), "it should have waited rather than spun");
    }

    @Test
    @Timeout(10)
    @DisplayName("wakeup releases a waiting pump from another thread")
    void wakeupCrossesThreads() throws Exception {
        var started = new CountDownLatch(1);

        var waker = new Thread(
                () -> {
                    try {
                        started.await(5, TimeUnit.SECONDS);
                        // The one call the SPI permits from off the UI thread.
                        backend.wakeup();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                },
                "waker");
        waker.start();

        started.countDown();
        var delivered = backend.pumpEvents(event -> {}, Duration.ofSeconds(30));
        waker.join();

        assertEquals(0, delivered, "a wakeup carries no event of its own");
    }

    @Test
    @Timeout(10)
    @DisplayName("everything except wakeup refuses another thread")
    void otherThreadsAreRefused() throws Exception {
        var window = backend.createWindow(SPEC);
        var failures = new ArrayList<Class<?>>();

        // AppKit requires window calls on the first thread, so the SPI requires
        // it everywhere -- a rule that only bites on macOS is a rule that gets
        // discovered at release time.
        var other = new Thread(
                () -> {
                    failures.add(assertThrows(BackendException.class, () -> backend.createWindow(SPEC))
                            .getClass());
                    failures.add(
                            assertThrows(BackendException.class, window::title).getClass());
                    failures.add(assertThrows(BackendException.class, () -> backend.windows())
                            .getClass());
                },
                "off-ui");
        other.start();
        other.join();

        assertEquals(3, failures.size());
    }

    @Test
    @DisplayName("a closed backend refuses further work")
    void closedBackendRefuses() {
        backend.close();

        assertTrue(backend.isClosed());
        assertThrows(BackendException.class, () -> backend.createWindow(SPEC));
    }

    @Test
    @DisplayName("closing the backend closes its windows")
    void closingBackendClosesWindows() {
        var window = backend.createWindow(SPEC);

        backend.close();

        assertFalse(window.isOpen());
    }

    @Test
    @DisplayName("a closed window refuses to present")
    void closedWindowRefusesPresent() {
        var window = backend.createWindow(SPEC);
        var frame = PixelBuffer.allocate(window.physicalSize(), PixelFormat.BGRA32_PREMULTIPLIED);
        window.close();

        assertThrows(BackendException.class, () -> window.present(frame, List.of()));
    }

    @Test
    @DisplayName("the title round-trips")
    void titleRoundTrips() {
        var window = backend.createWindow(SPEC);

        window.setTitle("Goldberry — untitled");

        assertEquals("Goldberry — untitled", window.title());
    }

    @Test
    @DisplayName("the display preferences are what a test sets, and nothing until it does")
    void displayPreferences() {
        assertEquals(DisplayPreferences.NONE, backend.displayPreferences());

        var contrast = new DisplayPreferences(true, false, false);
        backend.displayPreferences(contrast);

        assertEquals(contrast, backend.displayPreferences());
        assertThrows(NullPointerException.class, () -> backend.displayPreferences(null));
    }
}
