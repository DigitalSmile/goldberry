package dev.goldberry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.paint.Box;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.backend.headless.HeadlessBackend;
import dev.goldberry.render.backend.headless.HeadlessWindow;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.window.WindowSpec;

/// What the frame loop tells the platform changed.
///
/// The damage list is not advisory: SDL uploads the
/// enclosing span of it and nothing else, which is worth about a millisecond a
/// frame at 960×640. Nothing asserted on it before, so the frame loop could have
/// begun sending a wrong -- or an empty -- rectangle and every test would still
/// have passed while the window quietly stopped updating.
///
/// These pin the whole-window damage the loop sends today. When damage tracking
/// lands, they are the tests that have to change on purpose.
class WindowDamageTest {

    /// 150%: damage is in physical pixels, so a scale of 1 would hide a frame
    /// loop that reported logical ones.
    private static final DisplayScale SCALE = new DisplayScale(1.5f);

    private HeadlessBackend backend;

    @BeforeEach
    void installBackend() {
        // These drive the real frame loop, and `Window.paint` builds a `Frame`
        // whatever the backend is -- so a machine with no libgoldberry has no
        // rasterizer to paint into and this is a skip rather than a failure.
        RendererRequirement.enforce();
        backend = new HeadlessBackend(SCALE);
        GoldberryRuntime.install(backend);
    }

    @AfterEach
    void shutDown() {
        GoldberryRuntime.shutdown();
    }

    @Test
    @Timeout(10)
    @DisplayName("a painted frame reports the whole window as damaged, in physical pixels")
    void damageCoversTheWholeFrame() {
        var presented = runUntilPainted(LogicalSize.of(200f, 100f), 1, window -> {});

        var damage = presented.lastDamage();
        assertEquals(1, damage.size(), "one whole-window rectangle, not a list of pieces");

        var rect = damage.getFirst();
        assertEquals(0, rect.x());
        assertEquals(0, rect.y());
        // Spelled out rather than compared against physicalSize(), which would
        // pass just as happily if both were wrong: 200x100 logical at 150% is
        // 300x150, and a frame loop that forgot to scale would say 200x100.
        assertEquals(300, rect.width());
        assertEquals(150, rect.height());
    }

    @Test
    @Timeout(10)
    @DisplayName("the damage reported fits inside the frame that was presented")
    void damageFitsThePresentedFrame() {
        var presented = runUntilPainted(LogicalSize.of(320f, 240f), 1, window -> {});

        var frame = presented.lastFrame().orElseThrow();
        for (var rect : presented.lastDamage()) {
            assertTrue(rect.fitsWithin(frame.size()), () -> rect + " falls outside the presented " + frame.size());
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("damage follows a resize rather than staying at the old size")
    void damageFollowsAResize() {
        // Resize on the first frame, then let a second one paint against the new
        // size. The damage from that second frame is what is under test.
        var presented =
                runUntilPainted(LogicalSize.of(200f, 100f), 2, window -> window.resizeTo(LogicalSize.of(400f, 300f)));

        // 400x300 logical at 150%. Spelled out so the assertion still means
        // something if the resize silently did not happen -- comparing against
        // physicalSize() would then match the stale 300x150 and pass.
        var rect = presented.lastDamage().getFirst();
        assertEquals(600, rect.width(), "damage kept the pre-resize width");
        assertEquals(450, rect.height(), "damage kept the pre-resize height");
    }

    @Test
    @Timeout(10)
    @DisplayName("a live scale change redraws the whole tree even when the backing size stays the same")
    void scaleChangeAtConstantPixelSize() {
        var window = Window.open(WindowSpec.of("scale", LogicalSize.of(200, 100)));
        var platform = (HeadlessWindow) backend.windows().getFirst();
        var next = new DisplayScale(1.25f);
        var scales = new ArrayList<DisplayScale>();
        window.onScaleChange(scales::add);
        try (var tree = RenderTree.create()) {
            var box = Box.filled(0xFF204060);
            window.onPaint(frame -> {
                tree.update(frame, box);
                var damage = tree.damage(frame);
                tree.paint(frame, damage);
                window.damaged(damage);
                if (platform.presentCount() == 0) {
                    platform.rescaleTo(next);
                    platform.resizeTo(LogicalSize.of(240, 120));
                } else {
                    assertEquals(next, frame.scale());
                    assertEquals(LogicalSize.of(240, 120), frame.size());
                    Goldberry.stop();
                }
            });
            Goldberry.run();
        }
        assertEquals(List.of(next), scales);
        assertEquals(new DamageRect(0, 0, 300, 150), presentedDamage(platform));
    }

    @Test
    @Timeout(10)
    @DisplayName("a frame that could not be repainted in part uploads the whole window")
    void aFullRepaintUploadsTheWholeWindow() {
        // The resize flicker, reported as "black areas appear while dragging the
        // edge". Two facts that are each correct on their own:
        //
        //   - a resize reallocates the frame buffer, so the previous frame's
        //     pixels are gone and `canRepaintPartially()` says no. The painter
        //     therefore repaints everything, which is right.
        //   - the painter also reports which regions *changed*, and after a
        //     resize that is still a small list -- one control moved.
        //
        // Presenting that small list uploads a small rectangle of a buffer that
        // was entirely repainted, onto a platform surface that was entirely
        // reallocated. Everything outside it is whatever the compositor left
        // there, which is black.
        //
        // So the window overrides what it was told: a frame it could not repaint
        // in part is a frame it must upload in whole.
        var window = Window.open(WindowSpec.of("damage", LogicalSize.of(200f, 100f)));
        var backendWindow = (HeadlessWindow) backend.windows().getFirst();
        var painted = new int[1];
        var partialOnTheLastFrame = new boolean[1];

        window.onPaint(frame -> {
            frame.fill(0xFF204060);
            painted[0]++;
            if (painted[0] == 1) {
                backendWindow.resizeTo(LogicalSize.of(400f, 300f));
            }
            partialOnTheLastFrame[0] = window.canRepaintPartially();
            // What damage tracking reports on a frame where one control moved.
            window.damaged(List.of(new DamageRect(0, 0, 10, 10)));
            if (painted[0] >= 2) {
                Goldberry.stop();
            } else {
                window.repaint();
            }
        });

        Goldberry.run();

        assertFalse(
                partialOnTheLastFrame[0], "the buffer was reallocated by the resize, so this frame was a full repaint");
        var damage = presentedDamage(backendWindow);
        assertEquals(
                600, damage.width(), "a fully repainted frame uploaded only the region the painter said had changed");
        assertEquals(
                450, damage.height(), "a fully repainted frame uploaded only the region the painter said had changed");
    }

    @Test
    @Timeout(10)
    @DisplayName("a frame that could be repainted in part uploads only what changed")
    void aPartialRepaintUploadsOnlyTheDamage() {
        // The other half, and the reason the fix above is a clamp rather than
        // "always upload everything": at a steady size the buffer is the same one
        // and what the painter reports is exactly what should be uploaded, which
        // was measured at about a millisecond a frame.
        var window = Window.open(WindowSpec.of("damage", LogicalSize.of(200f, 100f)));
        var backendWindow = (HeadlessWindow) backend.windows().getFirst();
        var painted = new int[1];
        var partialOnTheLastFrame = new boolean[1];

        window.onPaint(frame -> {
            frame.fill(0xFF204060);
            painted[0]++;
            partialOnTheLastFrame[0] = window.canRepaintPartially();
            window.damaged(List.of(new DamageRect(0, 0, 10, 10)));
            if (painted[0] >= 3) {
                Goldberry.stop();
            } else {
                window.repaint();
            }
        });

        Goldberry.run();

        assertTrue(partialOnTheLastFrame[0], "the size never moved, so the third frame should have been partial");
        var damage = presentedDamage(backendWindow);
        assertEquals(10, damage.width(), "the reported damage was widened for no reason");
        assertEquals(10, damage.height(), "the reported damage was widened for no reason");
    }

    private static DamageRect presentedDamage(HeadlessWindow window) {
        var damage = window.lastDamage();
        assertEquals(1, damage.size(), () -> "expected one rectangle, got " + damage);
        return damage.getFirst();
    }

    /// Opens a window, runs the real event loop until it has painted `frames`
    /// times, and hands back the backend window holding what was presented.
    ///
    /// `onFirstFrame` runs inside the first paint, which is where a resize has to
    /// come from: the loop is single-threaded and the UI thread is inside the
    /// painter.
    private HeadlessWindow runUntilPainted(LogicalSize size, int frames, Consumer<HeadlessWindow> onFirstFrame) {
        var window = Window.open(WindowSpec.of("damage", size));
        var backendWindow = (HeadlessWindow) backend.windows().getFirst();
        var painted = new int[1];

        window.onPaint(frame -> {
            frame.fill(0xFF204060);
            painted[0]++;
            if (painted[0] == 1) {
                onFirstFrame.accept(backendWindow);
            }
            if (painted[0] >= frames) {
                Goldberry.stop();
            } else {
                window.repaint();
            }
        });

        Goldberry.run();

        assertTrue(painted[0] >= frames, () -> "painted only " + painted[0] + " frame(s)");
        assertTrue(backendWindow.presentCount() > 0, "the window never presented a frame");
        return backendWindow;
    }
}
