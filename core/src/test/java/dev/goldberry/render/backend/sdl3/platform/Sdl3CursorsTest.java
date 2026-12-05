package dev.goldberry.render.backend.sdl3.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.sdl.desktop.SdlSystemCursor;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.cursor.CursorPicture;
import dev.goldberry.render.cursor.CursorPictures;
import dev.goldberry.render.window.IconImage;

/// The pointer's shape on SDL: which size of a picture SDL is given, and the
/// platform's shape for one with no picture.
class Sdl3CursorsTest {

    private static CursorPicture size(int width) {
        return new CursorPicture(IconImage.of(width, width, (x, y) -> 0xFFC8A04A), width / 4, width / 8);
    }

    private static final CursorPictures GRAB =
            new CursorPictures(Cursor.GRAB, List.of(size(32), size(48), size(64), size(96)));

    @Nested
    @DisplayName("which sizes go to SDL")
    class Sizes {

        @Test
        @DisplayName("X11 draws a cursor pixel for pixel, and nothing else does")
        void pixelForPixel() {
            assertTrue(Sdl3Cursors.drawsPixelForPixel("x11"));
            assertFalse(Sdl3Cursors.drawsPixelForPixel("wayland"));
            assertFalse(Sdl3Cursors.drawsPixelForPixel("cocoa"));
            assertFalse(Sdl3Cursors.drawsPixelForPixel("windows"));
        }

        @Test
        @DisplayName("on X11 the size the scale wants goes alone")
        void x11() {
            assertEquals(List.of(64), widths(Sdl3Cursors.sizes(GRAB, true, 2)));
            assertEquals(List.of(48), widths(Sdl3Cursors.sizes(GRAB, true, 1.5)));
        }

        @Test
        @DisplayName("elsewhere every size goes, the 100% one first, and SDL picks")
        void elsewhere() {
            assertEquals(List.of(32, 48, 64, 96), widths(Sdl3Cursors.sizes(GRAB, false, 2)));
        }

        private static List<Integer> widths(List<CursorPicture> sizes) {
            return sizes.stream().map(CursorPicture::width).toList();
        }
    }

    @Test
    @DisplayName("without a picture a grab is the platform's move, and a pointer its hand")
    void systemShapes() {
        assertEquals(SdlSystemCursor.MOVE, Sdl3Cursors.systemShape(Cursor.GRAB));
        assertEquals(SdlSystemCursor.MOVE, Sdl3Cursors.systemShape(Cursor.GRABBING));
        assertEquals(SdlSystemCursor.POINTER, Sdl3Cursors.systemShape(Cursor.POINTER));
        for (var cursor : Cursor.values()) {
            // Exhaustive by the switch; this is the table being total at run time.
            Sdl3Cursors.systemShape(cursor);
        }
    }

    @Test
    @DisplayName("CSS's other keywords fall back to the nearest platform shape")
    void cssKeywords() {
        assertEquals(SdlSystemCursor.NS_RESIZE, Sdl3Cursors.systemShape(Cursor.N_RESIZE));
        assertEquals(SdlSystemCursor.NS_RESIZE, Sdl3Cursors.systemShape(Cursor.ROW_RESIZE));
        assertEquals(SdlSystemCursor.EW_RESIZE, Sdl3Cursors.systemShape(Cursor.W_RESIZE));
        assertEquals(SdlSystemCursor.NESW_RESIZE, Sdl3Cursors.systemShape(Cursor.NE_RESIZE));
        assertEquals(SdlSystemCursor.NWSE_RESIZE, Sdl3Cursors.systemShape(Cursor.SE_RESIZE));
        assertEquals(SdlSystemCursor.NOT_ALLOWED, Sdl3Cursors.systemShape(Cursor.NO_DROP));
        assertEquals(SdlSystemCursor.TEXT, Sdl3Cursors.systemShape(Cursor.VERTICAL_TEXT));
        assertEquals(SdlSystemCursor.DEFAULT, Sdl3Cursors.systemShape(Cursor.HELP));
    }
}
