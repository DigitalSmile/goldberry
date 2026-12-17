package dev.goldberry.render.backend.sdl3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.backend.sdl3.platform.Sdl3Cursors;
import dev.goldberry.render.cursor.CursorPicture;
import dev.goldberry.render.cursor.CursorPictures;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.window.IconImage;
import dev.goldberry.render.window.WindowSpec;

class Sdl3CursorIntegrationTest {
    private static CursorPicture size(int width) {
        return new CursorPicture(IconImage.of(width, width, (x, y) -> 0xFFC8A04A), width / 4, width / 8);
    }

    private static final CursorPictures GRAB =
            new CursorPictures(Cursor.GRAB, List.of(size(32), size(48), size(64), size(96)));

    /// Run X11's picture selection against SDL's dummy driver so the test can control the scale.
    @Test
    @DisplayName("a stationary X11 hand follows scale changes and keeps a hidden pointer hidden")
    void liveScale() {
        RendererRequirement.enforce();
        withBackend((backend, window) -> {
            try (var cursors = new Sdl3Cursors("x11")) {
                cursors.pictures(List.of(GRAB));
                cursors.show(Cursor.GRAB, 1);
                cursors.scaleChanged(window.handle(), 1.5);
                assertEquals(new Sdl3Cursors.PictureKey(Cursor.GRAB, 48), cursors.shownPicture());
                cursors.scaleChanged(window.handle(), 1);
                assertEquals(new Sdl3Cursors.PictureKey(Cursor.GRAB, 32), cursors.shownPicture());
                cursors.show(Cursor.NONE, 1);
                cursors.scaleChanged(window.handle(), 2);
                assertEquals(new Sdl3Cursors.PictureKey(Cursor.GRAB, 32), cursors.shownPicture());
                cursors.show(Cursor.GRAB, 2);
                assertEquals(new Sdl3Cursors.PictureKey(Cursor.GRAB, 64), cursors.shownPicture());
            }
        });
    }

    /// SDL's dummy driver makes a picture cursor out of any surface and no system cursor at all.
    @Test
    @DisplayName("a shape with a picture shows it, and taking the pictures away forgets it")
    void againstSdl() {
        RendererRequirement.enforce();
        withBackend((backend, window) -> {
            var grabbing = new CursorPictures(Cursor.GRABBING, List.of(size(32), size(64)));
            backend.setCursorPictures(List.of(GRAB, grabbing));
            var cursors = backend.cursorsForTest();

            window.setCursor(Cursor.GRAB);
            assertEquals(new Sdl3Cursors.PictureKey(Cursor.GRAB, 32), cursors.shownPicture());

            window.setCursor(Cursor.GRABBING);
            assertEquals(
                    new Sdl3Cursors.PictureKey(Cursor.GRABBING, 32),
                    cursors.shownPicture(),
                    "every size goes in on this driver, the 100% one first");

            backend.setCursorPictures(List.of());
            assertNull(cursors.shownPicture(), "taking the pictures away forgets the one shown");
            window.setCursor(Cursor.GRAB);
            assertNull(cursors.shownPicture(), "and the grab is the platform's move again");
        });
    }

    private static void withBackend(BiConsumer<Sdl3Backend, Sdl3Window> body) {
        var previousDriver = System.getProperty(Sdl3Backend.VIDEO_DRIVER_PROPERTY);
        var previousRate = System.getProperty("goldberry.frame.rate");
        System.setProperty(Sdl3Backend.VIDEO_DRIVER_PROPERTY, "dummy");
        System.setProperty("goldberry.frame.rate", "0");
        try (var backend = new Sdl3Backend()) {
            var window = (Sdl3Window) backend.createWindow(WindowSpec.of("cursor", LogicalSize.of(64, 64)));
            body.accept(backend, window);
        } finally {
            restore(Sdl3Backend.VIDEO_DRIVER_PROPERTY, previousDriver);
            restore("goldberry.frame.rate", previousRate);
        }
    }

    private static void restore(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }
}
