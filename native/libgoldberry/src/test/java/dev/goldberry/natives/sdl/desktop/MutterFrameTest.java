package dev.goldberry.natives.sdl.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.natives.x11.MutterHints;

class MutterFrameTest {

    private static final Duration IDLE = Duration.ofSeconds(1);
    private final Hints hints = new Hints();
    private boolean live = true;
    private final MutterFrame frame = new MutterFrame(hints, 1, () -> live, 0);

    @Test
    void staleHeaderWaitsForMutterToReleaseTheClient() {
        frame.scaleChanged(2, 0);
        hints.height = 38;
        assertTrue(tick(0).compareTo(IDLE) < 0);
        assertTrue(hints.requests.isEmpty());
        tick(300);
        tick(320);
        assertEquals(List.of(false), hints.requests);
        hints.framed = false;
        tick(340);
        assertEquals(List.of(false, true), hints.requests);
        hints.framed = true;
        // A late frame helper can leave the old extents on the client until after the next pump.
        assertEquals(IDLE, tick(620));
        hints.height = 74;
        frame.scaleChanged(1, 650_000_000);
        tick(950);
        hints.framed = false;
        tick(970);
        assertEquals(List.of(false, true, false, true), hints.requests);
    }

    @Test
    void restoreEvenIfTheManagerNeverAcknowledges() {
        frame.scaleChanged(2, 0);
        tick(300);
        frame.scaleChanged(1, 310_000_000);
        tick(600);
        assertEquals(List.of(false, true), hints.requests);
        frame.scaleChanged(2, 610_000_000);
        tick(900);
        assertEquals(List.of(false, true, false), hints.requests);
    }

    @Test
    void delayedInitialFrameAndMissingMeasurement() {
        hints.framed = false;
        var late = new MutterFrame(hints, 1, () -> live, 0);
        hints.framed = true;
        late.beforeWait(IDLE, 300_000_000, true);
        late.scaleChanged(2, 400_000_000);
        hints.height = 0;
        late.beforeWait(IDLE, 700_000_000, true);
        assertTrue(hints.requests.isEmpty());
        late.scaleChanged(1.5f, 800_000_000);
        hints.height = 37;
        late.beforeWait(IDLE, 1_100_000_000, true);
        assertEquals(List.of(false), hints.requests);
    }

    @Test
    void leaveCorrectOrUnmanagedFramesAlone() {
        frame.scaleChanged(2, 0);
        hints.height = 74;
        tick(300);
        frame.scaleChanged(1, 400_000_000);
        hints.framed = false;
        tick(700);
        assertTrue(hints.requests.isEmpty());
    }

    @Test
    void coalesceChangesBeforeTheWindowManagerSettles() {
        frame.scaleChanged(2, 0);
        frame.scaleChanged(1, 100_000_000);
        tick(500);
        assertTrue(hints.requests.isEmpty());
    }

    @Test
    void neverWriteToAReplacementWindow() {
        frame.scaleChanged(2, 0);
        tick(300);
        live = false;
        tick(600);
        assertEquals(List.of(false), hints.requests);
    }

    @Test
    void deferWhileHiddenButFinishAnyRestoreAlreadyStarted() {
        frame.scaleChanged(2, 0);
        assertEquals(IDLE, frame.beforeWait(IDLE, 300_000_000, false));
        assertTrue(hints.requests.isEmpty());
        tick(310);
        hints.framed = false;
        frame.beforeWait(IDLE, 400_000_000, false);
        assertEquals(List.of(false, true), hints.requests);
    }

    @Test
    void leaveNewDecorationRequestsAloneDuringRestore() {
        frame.scaleChanged(2, 0);
        tick(300);
        hints.custom = true;
        tick(600);
        assertEquals(List.of(false), hints.requests);
    }

    @Test
    void leaveCustomHintsAlone() {
        frame.scaleChanged(2, 0);
        hints.custom = true;
        tick(300);
        assertTrue(hints.requests.isEmpty());
    }

    private Duration tick(long millis) {
        return frame.beforeWait(IDLE, Duration.ofMillis(millis).toNanos(), true);
    }

    private static final class Hints implements MutterHints {
        private final List<Boolean> requests = new ArrayList<>();
        private boolean framed = true;
        private boolean custom;
        private boolean decorated = true;
        private int height = 37;

        @Override
        public boolean framed() {
            return framed;
        }

        @Override
        public int top() {
            return height;
        }

        @Override
        public boolean decorated() {
            return !custom && decorated;
        }

        @Override
        public boolean undecorated() {
            return !custom && !decorated;
        }

        @Override
        public void decorations(boolean enabled) {
            requests.add(enabled);
            decorated = enabled;
        }
    }
}
