package dev.goldberry.widgets;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import dev.goldberry.Goldberry;
import dev.goldberry.Host;
import dev.goldberry.render.backend.headless.HeadlessBackend;
import dev.goldberry.render.backend.headless.HeadlessPopup;
import dev.goldberry.render.backend.headless.HeadlessWindow;

/// The moves a test makes when it drives the **real** frame loop.
///
/// ## What these tests are
///
/// A handful of tests here do not build an [dev.goldberry.widget.ElementTree]
/// and poke it: they start the launcher against a [HeadlessBackend], post backend
/// events at it, and assert on the windows that came out. That is the shipping
/// path — a real router hit-testing a frame a real popup painted — and it is the
/// only way to test the half of the toolkit that is a *window* rather than a
/// tree.
public final class TestLoop {

    private TestLoop() {}

    /// Posted events reach the router in the pump before the next timer pass.
    public static void afterPump(Host host, Runnable then) {
        host.after(Duration.ZERO, () -> Goldberry.ui().execute(then));
    }

    public static void afterFirstFrame(Host host, Runnable then) {
        when(host, "the first frame", () -> !host.frames().isEmpty(), then);
    }

    public static void afterPopups(Host host, HeadlessBackend backend, int count, Runnable then) {
        when(
                host,
                count + " painted popups",
                () -> {
                    var windows = popups(backend);
                    return windows.size() == count && windows.stream().allMatch(popup -> popup.presentCount() > 0);
                },
                then);
    }

    public static void afterRepaint(Host host, HeadlessWindow window, int before, Runnable then) {
        when(host, "a repaint", () -> window.presentCount() > before && !window.isFramePending(), then);
    }

    /// The renderer works even when a test has stopped virtual time. Poll on
    /// the UI executor so a failed condition or callback reaches the launcher.
    public static void when(Host host, String step, BooleanSupplier ready, Runnable then) {
        var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        afterPump(host, () -> poll(step, ready, then, deadline));
    }

    private static void poll(String step, BooleanSupplier ready, Runnable then, long deadline) {
        if (ready.getAsBoolean()) {
            // A background thread may already have posted the result we waited for.
            Goldberry.ui().execute(then);
        } else if (System.nanoTime() - deadline >= 0) {
            throw new AssertionError("Timed out waiting for " + step);
        } else {
            CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS, Goldberry.ui())
                    .execute(() -> poll(step, ready, then, deadline));
        }
    }

    /// Every popup window `backend` is currently showing, in the order it opened
    /// them.
    ///
    /// A popup is a window like any other to the backend, so "is the menu open"
    /// and "did closing one close the stack" are both questions about which of
    /// its windows are popups.
    ///
    /// @param backend the backend the launcher was installed against
    public static List<HeadlessPopup> popups(HeadlessBackend backend) {
        return backend.windows().stream()
                .filter(HeadlessPopup.class::isInstance)
                .map(HeadlessPopup.class::cast)
                .toList();
    }
}
