package dev.goldberry.vector.view.figure;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import dev.goldberry.image.Image;
import dev.goldberry.image.ImageDecodeException;
import dev.goldberry.image.ScalableImage;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.vector.Svg;
import dev.goldberry.vector.view.SvgSource;
import dev.goldberry.vector.view.SvgView;

/// A document an [SvgView] has read and checked: its bytes, its key, its
/// natural size, and its drawings in each colour asked for.
///
/// Read once, off the UI thread, and parsed there once in black to learn its
/// size and that it is a document at all. A drawing in another `currentColor`
/// is the bytes parsed again with it, which for an icon is a fraction of a
/// millisecond, and remembered: a theme has a handful of colours a view is
/// drawn in.
public final class SvgDocument {

    /// How many drawings, of every document and colour, are remembered.
    static final int REMEMBERED = 128;

    private static final float PREVIEW_SIDE = 256;

    /// One document in one colour.
    private record Key(String document, int argb) {}

    /// A preview for the first paint, with the original logical size for layout.
    private record Drawing(Image image, LogicalSize naturalSize) {}

    private record Preview(Svg document, LogicalSize naturalSize) implements ScalableImage {
        @Override
        public Image render(PhysicalSize size) {
            return document.render(size);
        }
    }

    /// Bounded previews, least recently used first. The frame rasterizes their
    /// documents at the size they cover, using the shared raster cache.
    private static final Map<Key, Drawing> DRAWINGS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Drawing> eldest) {
            return size() > REMEMBERED;
        }
    };

    private final byte[] bytes;
    private final String key;
    private final LogicalSize naturalSize;

    private SvgDocument(byte[] bytes, String key, LogicalSize naturalSize) {
        this.bytes = bytes;
        this.key = key;
        this.naturalSize = naturalSize;
    }

    /// Reads `source` and checks it is a document, blocking.
    ///
    /// @throws java.io.UncheckedIOException when it cannot be read
    /// @throws ImageDecodeException          when it is not a document
    /// @throws IllegalStateException         when `libgoldberry-vector` is not
    ///                                       available here
    public static SvgDocument read(SvgSource source) {
        var bytes = source.read();
        var key = digest(bytes);
        var black = draw(key, bytes, Svg.DEFAULT_CURRENT_COLOR);
        return new SvgDocument(bytes, key, black.naturalSize());
    }

    /// The size the document gives itself, in logical pixels.
    public LogicalSize naturalSize() {
        return naturalSize;
    }

    /// A bounded raster with `currentColor` set to `argb`, carrying the document
    /// so the frame can draw it at the pixels it covers.
    Image in(int argb) {
        return draw(key, bytes, argb).image();
    }

    /// The SHA-256 of `bytes`, in hex: the identity of the encoded drawing.
    public static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java has SHA-256", e);
        }
    }

    private static Drawing draw(String key, byte[] bytes, int argb) {
        var remembered = new Key(key, argb);
        synchronized (DRAWINGS) {
            var drawn = DRAWINGS.get(remembered);
            if (drawn != null) {
                return drawn;
            }
        }
        var document = Svg.parse(ByteBuffer.wrap(bytes), argb);
        var natural = document.naturalSize();
        var scale = Math.min(1, PREVIEW_SIDE / Math.max(natural.width(), natural.height()));
        Drawing drawn;
        try {
            var preview = new Preview(document, new LogicalSize(natural.width() * scale, natural.height() * scale));
            drawn = new Drawing(Image.of(preview), natural);
        } catch (RuntimeException | Error failure) {
            document.close();
            throw failure;
        }
        synchronized (DRAWINGS) {
            var raced = DRAWINGS.putIfAbsent(remembered, drawn);
            return Objects.requireNonNullElse(raced, drawn);
        }
    }

    /// Forgets every drawing, for a test.
    public static void forget() {
        synchronized (DRAWINGS) {
            DRAWINGS.clear();
        }
    }

    /// How many drawings are remembered, for a test.
    public static int remembered() {
        synchronized (DRAWINGS) {
            return DRAWINGS.size();
        }
    }
}
