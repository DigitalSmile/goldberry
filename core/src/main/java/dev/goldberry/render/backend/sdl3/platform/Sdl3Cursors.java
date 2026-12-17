package dev.goldberry.render.backend.sdl3.platform;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.natives.sdl.SdlWindowHandle;
import dev.goldberry.natives.sdl.desktop.SdlColorCursor;
import dev.goldberry.natives.sdl.desktop.SdlCursors;
import dev.goldberry.natives.sdl.desktop.SdlSystemCursor;
import dev.goldberry.natives.sdl.window.SdlIconImage;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.cursor.CursorPicture;
import dev.goldberry.render.cursor.CursorPictures;

/// What the pointer looks like on SDL: the application's picture for a shape
/// when it gave one, and the platform's own shape otherwise.
///
/// SDL's cursor is process-global — one pointer, one shape — so there is one of
/// these per backend, and the window that asks is by definition the one the
/// pointer is in.
///
/// ## Which size of a picture
///
/// SDL draws a picture cursor at a display scale in one of two ways. On
/// Wayland and macOS, and on Windows with the hint [SdlCursors] sets, the
/// surface it is given is the cursor at 100% and the larger sizes hung off it
/// are picked from by the display's scale, so every size goes in. On X11 the
/// surface is drawn pixel for pixel and the alternates are not read, so the
/// size the window's scale wants goes in alone.
public final class Sdl3Cursors implements AutoCloseable {

    private static final Logger LOG = Logs.of(Sdl3Cursors.class);

    /// Whether SDL draws a picture cursor's pixels as they are, whatever the
    /// display's scale.
    private final boolean pixelForPixel;

    /// The cursors, created on first use.
    ///
    /// Lazy and optional, for the reason `SdlVideo.optionalDowncall` is: a
    /// `libgoldberry` built before the cursor symbols were exported would
    /// otherwise stop opening windows at all, to enable a nicety. An application
    /// that never sets a cursor never creates one either.
    private @Nullable SdlCursors cursors;

    private boolean unavailable;

    private Map<Cursor, CursorPictures> pictures = Map.of();

    /// Whether the pointer is hidden, by [Cursor#NONE].
    private boolean hidden;
    private Cursor requested = Cursor.DEFAULT;
    private double x11Scale;

    /// @param videoDriver the video driver SDL is running, by SDL's name for it
    public Sdl3Cursors(String videoDriver) {
        this.pixelForPixel = drawsPixelForPixel(videoDriver);
    }

    /// Whether `videoDriver` draws a picture cursor pixel for pixel, rather than
    /// choosing a size by the display's scale.
    static boolean drawsPixelForPixel(String videoDriver) {
        return "x11".equals(videoDriver);
    }

    /// Gives shapes the application's pictures, replacing any given before.
    public void pictures(List<CursorPictures> given) {
        Objects.requireNonNull(given, "pictures");
        var byShape = new EnumMap<Cursor, CursorPictures>(Cursor.class);
        for (var picture : given) {
            byShape.put(picture.shape(), picture);
        }
        pictures = Map.copyOf(byShape);
        if (cursors != null) {
            cursors.forgetPictures();
        }
    }

    /// Shows `shape` on a window at a display scale of `scale`.
    public void show(Cursor shape, double scale) {
        requested = Objects.requireNonNull(shape, "shape");
        if (pixelForPixel && x11Scale == 0) {
            x11Scale = scale;
        }
        var sdl = cursors();
        if (sdl == null) {
            return;
        }
        if (shape == Cursor.NONE) {
            if (!hidden) {
                sdl.hide();
                hidden = true;
            }
            return;
        }
        if (hidden) {
            sdl.show();
            hidden = false;
        }
        var picture = pictures.get(shape);
        if (picture != null) {
            var sizes = sizes(picture, pixelForPixel, scale);
            var key = new PictureKey(shape, sizes.getFirst().width());
            if (sdl.set(key, () -> toSdl(sizes))) {
                return;
            }
            // Said once: SdlCursors remembers a picture it could not make, and
            // the platform's shape below is what the pointer shows meanwhile.
            LOG.trace("the {} cursor's picture could not be shown; showing the platform's", shape);
        }
        sdl.set(systemShape(shape));
    }

    /// Refreshes the active shape even when the pointer has not moved.
    public void scaleChanged(SdlWindowHandle window, double scale) {
        // X11 reports its one display-wide scale change once per window.
        if (cursors == null || (pixelForPixel && x11Scale == scale)) {
            return;
        }
        cursors.scaleChanged(window);
        if (pixelForPixel) {
            x11Scale = scale;
            show(requested, scale);
        }
    }

    /// The sizes of `picture` that go to SDL, the one it draws at 100% first.
    static List<CursorPicture> sizes(CursorPictures picture, boolean pixelForPixel, double scale) {
        return pixelForPixel ? List.of(picture.nearest(scale)) : picture.sizes();
    }

    /// The platform shape for a toolkit one, when the application gave it no
    /// picture.
    ///
    /// Some of the toolkit's shapes have no system cursor anywhere: `grab` and
    /// `grabbing` are a CSS invention that X11's cursor font, Win32's `IDC_*`
    /// set and `SDL_SystemCursor` all lack. Without a picture they fall back to
    /// `move`, which says "this can be dragged" less precisely rather than
    /// saying nothing, and the rest of CSS's keywords to the nearest shape each
    /// as [Cursor] lists.
    static SdlSystemCursor systemShape(Cursor cursor) {
        return switch (cursor) {
            case DEFAULT -> SdlSystemCursor.DEFAULT;
            case POINTER -> SdlSystemCursor.POINTER;
            case TEXT -> SdlSystemCursor.TEXT;
            case MOVE, GRAB, GRABBING, ALL_SCROLL -> SdlSystemCursor.MOVE;
            case WAIT -> SdlSystemCursor.WAIT;
            case PROGRESS -> SdlSystemCursor.PROGRESS;
            case CROSSHAIR, CELL, ZOOM_IN, ZOOM_OUT -> SdlSystemCursor.CROSSHAIR;
            case NOT_ALLOWED, NO_DROP -> SdlSystemCursor.NOT_ALLOWED;
            case EW_RESIZE, COL_RESIZE, E_RESIZE, W_RESIZE -> SdlSystemCursor.EW_RESIZE;
            case NS_RESIZE, ROW_RESIZE, N_RESIZE, S_RESIZE -> SdlSystemCursor.NS_RESIZE;
            case NESW_RESIZE, NE_RESIZE, SW_RESIZE -> SdlSystemCursor.NESW_RESIZE;
            case NWSE_RESIZE, NW_RESIZE, SE_RESIZE -> SdlSystemCursor.NWSE_RESIZE;
            case HELP, CONTEXT_MENU, ALIAS, COPY -> SdlSystemCursor.DEFAULT;
            case VERTICAL_TEXT -> SdlSystemCursor.TEXT;
            // Never asked for: `show` hides the pointer instead.
            case NONE -> SdlSystemCursor.DEFAULT;
        };
    }

    /// The picture cursor shown, or null when it is a platform shape or the
    /// cursors are not made yet: what a test reads.
    @Nullable
    public PictureKey shownPicture() {
        return cursors != null && cursors.currentPicture() instanceof PictureKey key ? key : null;
    }

    @Override
    public void close() {
        if (cursors != null) {
            cursors.close();
            cursors = null;
        }
    }

    private @Nullable SdlCursors cursors() {
        if (unavailable) {
            return null;
        }
        if (cursors == null) {
            try {
                cursors = new SdlCursors();
            } catch (UnsatisfiedLinkError e) {
                unavailable = true;
                LOG.debug("libgoldberry exports no cursor calls; the pointer keeps its default shape", e);
                return null;
            }
        }
        return cursors;
    }

    private static SdlColorCursor toSdl(List<CursorPicture> sizes) {
        var images = sizes.stream()
                .map(size -> new SdlIconImage(
                        size.image().pixels(),
                        size.image().size().width(),
                        size.image().size().height()))
                .toList();
        var base = sizes.getFirst();
        return new SdlColorCursor(images, base.hotX(), base.hotY());
    }

    /// One picture cursor SDL made: a shape at the width of the picture it was
    /// made from first.
    public record PictureKey(Cursor shape, int width) {}
}
