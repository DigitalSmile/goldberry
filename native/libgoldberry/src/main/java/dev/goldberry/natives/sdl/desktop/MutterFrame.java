package dev.goldberry.natives.sdl.desktop;

import java.time.Duration;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;

import dev.goldberry.natives.sdl.SdlVideo;
import dev.goldberry.natives.sdl.SdlWindowHandle;
import dev.goldberry.natives.sdl.window.NativeWindowHandle;
import dev.goldberry.natives.x11.MutterHints;

/// Watches one decorated X11 window while it is mapped. Mutter can leave its
/// GTK title bar at the previous scale even after resizing the client.
/// Only SDL's UI thread reads or changes the window's decoration request.
///
/// Read more: [Windows](https://goldberry.dev/docs/guide/windows.html).
public final class MutterFrame {

    // Let the desktop finish its own resize before checking the frame.
    private static final long SETTLE = Duration.ofMillis(250).toNanos();
    private static final long POLL = Duration.ofMillis(8).toNanos();
    private static final long LIMIT = Duration.ofMillis(250).toNanos();

    private final MutterHints hints;
    private final BooleanSupplier sameWindow;

    private enum Step {
        IDLE,
        CHECK,
        RESTORE
    }

    private Step step = Step.IDLE;
    private float scale;
    private float measuredScale;
    private int height;
    private long due;
    private long restoreBy;

    /// Watches a top-level window after the window manager has framed it.
    /// Returns null on other window systems or with nonstandard decoration hints.
    public static @Nullable MutterFrame watch(SdlWindowHandle handle, float scale) {
        var video = SdlVideo.get();
        var display = video.x11Display(handle);
        if (display.isEmpty()) {
            return null;
        }
        var window = video.nativeHandle(handle).orElse(null);
        if (window == null || window.kind() != NativeWindowHandle.Kind.X11) {
            return null;
        }
        var hints = MutterHints.open(display.getAsLong(), window.value());
        if (hints == null || !hints.decorated()) {
            return null;
        }
        return new MutterFrame(
                hints,
                scale,
                () -> !handle.isDestroyed()
                        && window.equals(video.nativeHandle(handle).orElse(null)),
                System.nanoTime());
    }

    MutterFrame(MutterHints hints, float scale, BooleanSupplier sameWindow, long now) {
        this.hints = hints;
        this.sameWindow = sameWindow;
        this.scale = scale;
        measuredScale = scale;
        height = hints.framed() ? hints.top() : 0;
        // The frame helper may publish its first measurement after SDL reports the map.
        if (height == 0) {
            step = Step.CHECK;
            due = now + SETTLE;
        }
    }

    /// Coalesces changes during a monitor switch. A pending restore takes precedence.
    public void scaleChanged(float next, long now) {
        if (scale != next) {
            scale = next;
            if (step != Step.RESTORE) {
                step = Step.CHECK;
                due = now + SETTLE;
            }
        }
    }

    /// Advances a pending refresh and shortens the SDL wait until its next step.
    /// A hidden or fullscreen client can finish a restore but must not start one.
    public Duration beforeWait(Duration wait, long now, boolean visible) {
        if (step == Step.IDLE || (!visible && step != Step.RESTORE)) {
            return wait;
        }
        if (now - due >= 0) {
            var pending = step;
            step = Step.IDLE;
            if (!sameWindow.getAsBoolean()) {
                return wait;
            }
            if (pending == Step.RESTORE) {
                restore(now);
            } else {
                measure(now);
            }
        }
        if (step == Step.IDLE) {
            return wait;
        }
        var remaining = Duration.ofNanos(due - now);
        return remaining.compareTo(wait) < 0 ? remaining : wait;
    }

    private void measure(long now) {
        var top = hints.top();
        if (top == 0 || !hints.framed() || !hints.decorated()) {
            return;
        }
        // Rounding the same GTK header on a new pixel grid can change its height by one.
        if (height > 0 && Math.abs(top - height) <= 1 && Math.abs(top - expectedHeight()) > 1) {
            step = Step.RESTORE;
            restoreBy = now + LIMIT;
            due = now + POLL;
            hints.decorations(false);
        } else {
            height = top;
            measuredScale = scale;
        }
    }

    private int expectedHeight() {
        return Math.round(height * scale / measuredScale);
    }

    private void restore(long now) {
        // Mutter rereads the property. Two consecutive writes can look like no change.
        var stillFramed = hints.framed();
        if (stillFramed && now - restoreBy < 0) {
            step = Step.RESTORE;
            due = now + POLL;
        } else if (hints.undecorated()) {
            hints.decorations(true);
            // The old extents can outlive their frame. Only advance on acknowledgement.
            if (!stillFramed) {
                height = expectedHeight();
                measuredScale = scale;
            }
        }
    }
}
