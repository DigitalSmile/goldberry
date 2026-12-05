package dev.goldberry.render.backend.sdl3.pacing;

import java.time.Duration;

import dev.goldberry.render.backend.sdl3.Sdl3Backend;

/// Holds a frame back until the display could plausibly want it.
///
/// The frame loop asks for a repaint from inside the painter, so left alone it
/// runs as fast as `present` will return. Measured, that is ~105–145 fps into a
/// 59.96 Hz panel: two frames in five are rasterized, uploaded to a texture, and
/// discarded without ever being scanned out. A frame nobody
/// sees costs its paint *and* its present, which is more than anything left to
/// win inside either half.
///
/// The correct pacer is the display's own vertical blank, and
/// [Sdl3Backend#VSYNC_PROPERTY] asks SDL for exactly that. Where the GL stack
/// honours it, this class has nothing to do — frames arrive slower than the
/// interval and every one is emitted immediately. Where it does not — a
/// virtualized driver, `llvmpipe`, a compositor with a deep swapchain — this is
/// the backstop, and it needs a number nobody can guess, which is why it is off
/// unless asked for.
///
/// Pure and clock-injected: every decision is a function of the nanosecond
/// stamps handed in, so the interesting cases are testable without a display.
public final class FramePacer {

    /// Frames per second to hold the loop to, overriding the display's own rate.
    ///
    /// Rarely needed now that the rate is read from the display; it exists for
    /// measuring a deliberately unpaced loop (`0`) and for pinning a rate a
    /// driver reports wrongly.
    public static final String RATE_PROPERTY = "goldberry.frame.rate";

    /// Nanoseconds between frames, or zero when unpaced.
    private long intervalNanos;

    /// Whether [#RATE_PROPERTY] set the interval. An explicit rate is never
    /// overwritten by what the display reports — that is the point of setting it.
    private final boolean explicit;

    /// When the last frame was handed out. Zero until the first one, so the
    /// first frame is never delayed — it is the one the start-up timeline
    /// measures.
    private long lastFrameAt;

    private boolean started;

    FramePacer(long intervalNanos) {
        this(intervalNanos, true);
    }

    private FramePacer(long intervalNanos, boolean explicit) {
        this.intervalNanos = Math.max(0L, intervalNanos);
        this.explicit = explicit;
    }

    /// Nanoseconds between frames at `fps`, or zero for a rate that cannot pace
    /// anything.
    static long intervalForRate(double fps) {
        return fps > 0 ? (long) (1_000_000_000L / fps) : 0L;
    }

    /// Reads the pacer's configuration.
    ///
    /// Without [#RATE_PROPERTY] the pacer starts unpaced and waits to be told the
    /// display's rate by [#useDisplayRate]. It does not default to a guess: a
    /// toolkit that capped a 144 Hz panel at 60 because it never asked would be a
    /// regression dressed as an optimization.
    ///
    /// A rate that will not parse is ignored rather than fatal: a malformed
    /// tuning flag should not stop a window opening.
    public static FramePacer fromProperties() {
        var raw = System.getProperty(RATE_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return new FramePacer(0L, false);
        }
        try {
            return new FramePacer(intervalForRate(Double.parseDouble(raw.trim())), true);
        } catch (NumberFormatException e) {
            return new FramePacer(0L, false);
        }
    }

    /// Adopts the rate the display reports, unless [#RATE_PROPERTY] already said
    /// otherwise.
    ///
    /// `hz` of zero means the platform would not say — some drivers never fill
    /// `refresh_rate` in — and leaves the pacer as it was rather than stalling
    /// the loop on a divide by zero.
    ///
    /// @return whether this call changed the interval
    public boolean useDisplayRate(double hz) {
        if (explicit) {
            return false;
        }
        var updated = intervalForRate(hz);
        if (updated == intervalNanos) {
            return false;
        }
        intervalNanos = updated;
        return true;
    }

    /// Whether the interval came from [#RATE_PROPERTY] rather than the display.
    public boolean isExplicit() {
        return explicit;
    }

    /// Whether this pacer does anything at all.
    public boolean isPacing() {
        return intervalNanos > 0;
    }

    /// How long until a frame requested now could be emitted.
    ///
    /// Zero means "now", and is what an unpaced pacer and a first frame both
    /// return. Never negative: a caller turning this into a timeout must not be
    /// handed a number that means "wait forever".
    public long nanosUntilDue(long nowNanos) {
        if (!isPacing() || !started) {
            return 0L;
        }
        var elapsed = nowNanos - lastFrameAt;
        return elapsed >= intervalNanos ? 0L : intervalNanos - elapsed;
    }

    /// Whether a frame requested now may be emitted.
    public boolean isDue(long nowNanos) {
        return nanosUntilDue(nowNanos) == 0L;
    }

    /// Whether a window may have a frame now: the display wants one, if the
    /// window waits for it, and the window's own cap allows one.
    ///
    /// @param waitsForTheDisplay whether the window presents in a mode that
    ///                           waits for the vertical blank
    public boolean isDue(long nowNanos, FrameCap cap, boolean waitsForTheDisplay) {
        return (!waitsForTheDisplay || isDue(nowNanos)) && cap.isDue(nowNanos);
    }

    /// Records that a frame was handed out at `nowNanos`.
    ///
    /// Stamped when the frame is *emitted* rather than when it is presented, so
    /// the interval measures paint-start to paint-start. Stamping at present
    /// would add the frame's own cost to every gap and pace the loop slower than
    /// asked.
    public void frameEmitted(long nowNanos) {
        lastFrameAt = nowNanos;
        started = true;
    }

    /// How many of the display's refreshes went by with a frame **wanted and
    /// undelivered**.
    ///
    /// The pacer's half of a dropped frame, and the half nothing above the
    /// backend can see. A
    /// [dev.goldberry.stats.FrameRing] records the frames that
    /// were painted, so the gap left by a frame that was never painted is
    /// invisible to it: sixty frames at 30 fps and sixty frames at 60 fps are
    /// both "sixty frames", and only one of them missed every other refresh.
    ///
    /// **Not the gap since the last frame.** An idle loop asks for nothing, and a
    /// window that sat untouched for a minute has not dropped three thousand
    /// frames — it has drawn every one it was asked for. What counts is the
    /// interval between the moment a frame *could* have been emitted and the
    /// moment one was:
    ///
    /// - the request arrived at `pendingSinceNanos`;
    /// - the previous frame plus one interval is the earliest the display could
    ///   have wanted another;
    /// - whichever of those is later is when this frame was **due**, and every
    ///   whole interval between then and now is a refresh that showed the
    ///   previous frame again.
    ///
    /// Zero for an unpaced pacer and for the first frame, neither of which has an
    /// interval to be late against.
    ///
    /// @param pendingSinceNanos when the frame now being emitted was asked for
    /// @param nowNanos          when it is being emitted
    public int missedRefreshes(long pendingSinceNanos, long nowNanos) {
        if (!isPacing() || !started) {
            return 0;
        }
        var due = Math.max(pendingSinceNanos, lastFrameAt + intervalNanos);
        var late = nowNanos - due;
        return late < intervalNanos ? 0 : (int) (late / intervalNanos);
    }

    /// The wait a pump should use: the caller's timeout, shortened if a frame
    /// comes due first.
    ///
    /// Without this the loop would defer a frame and then sleep in
    /// `SDL_WaitEventTimeout` until something unrelated woke it — on an idle
    /// window, up to the event loop's one-second heartbeat. The frame would be
    /// held for a second rather than for the rest of its interval.
    ///
    /// Asked once for each window with a frame pending, the wait shortened by
    /// each in turn. The window's frame is due when the display wants one, if
    /// it waits for the display, and when its own cap allows, whichever is
    /// later. A frame that nothing holds back is left to the wakeup its
    /// request pushed, which ends the wait by itself.
    ///
    /// @param waitsForTheDisplay whether the window presents in a mode that
    ///                           waits for the vertical blank
    public Duration capWait(Duration timeout, FrameCap cap, boolean waitsForTheDisplay, long nowNanos) {
        var paced = waitsForTheDisplay && isPacing();
        if (!paced && !cap.isCapped()) {
            return timeout;
        }
        var until = Math.max(paced ? nanosUntilDue(nowNanos) : 0L, cap.nanosUntilDue(nowNanos));
        return until < timeout.toNanos() ? Duration.ofNanos(until) : timeout;
    }

    /// The configured interval, for logging.
    public Duration interval() {
        return Duration.ofNanos(intervalNanos);
    }
}
