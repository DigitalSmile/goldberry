package dev.goldberry.image.scalable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.Goldberry;
import dev.goldberry.image.Image;
import dev.goldberry.image.ScalableImage;
import dev.goldberry.log.Logs;
import dev.goldberry.render.model.PhysicalRect;
import dev.goldberry.render.model.PhysicalSize;

/// The rasters of scalable images, by document and pixel size: what a frame
/// draws an [Image] with a [ScalableImage] behind it from, so the picture is
/// made for the device pixels it covers rather than stretched from its natural
/// size.
///
/// ## When a raster is drawn
///
/// Where it is cheap, at once: outside a running toolkit (a test, an offscreen
/// render), or when the document's last raster says this one takes under
/// [#SYNC_BUDGET_NANOS]. A document not drawn yet is cheap up to
/// [#UNMEASURED_SYNC_PIXELS] pixels. Otherwise on a virtual thread, and until it
/// arrives the frame draws the document's most recent raster of another size,
/// or its natural one, scaled; on arrival [PictureArrivals] moves and the
/// window paints again. One background draw runs per document. Each view
/// of it keeps only its most recent request until that draw finishes.
///
/// ## How much is kept
///
/// Bounded by bytes, least recently drawn first, as the image cache is.
/// Above the entire budget the frame scales an existing raster. A
/// raster that cannot be drawn (larger than the document's implementation
/// draws, or of a document since released) is remembered as the natural one,
/// so it is not asked for on every frame.
public final class ScalableRasters {

    /// 64 MiB of premultiplied pixels.
    public static final long DEFAULT_CAPACITY = 64L * 1024 * 1024;

    /// The most a raster is drawn in while a frame waits for it: 2 ms.
    public static final long SYNC_BUDGET_NANOS = 2_000_000L;

    /// The largest raster of a document not drawn yet that is drawn at once: 256²
    /// pixels.
    public static final long UNMEASURED_SYNC_PIXELS = 256L * 256;

    private static final ScopedValue<Painting> PAINTING = ScopedValue.newInstance();

    /// One painter can draw the same image at several sizes in a single frame.
    private record View(Object owner, int draw) {}

    private static final class Painting {
        final Object owner;
        int draw;

        Painting(Object owner) {
            this.owner = owner;
        }
    }

    /// Identifies draws by their order within the retained box or window across resizes.
    public static void paint(Object owner, Runnable painter) {
        ScopedValue.where(PAINTING, new Painting(owner)).run(painter);
    }

    private static final Logger LOG = Logs.of(ScalableRasters.class);

    private static final ScalableRasters SHARED = new ScalableRasters(DEFAULT_CAPACITY);

    /// One document at one size.
    private record Key(ScalableImage document, PhysicalSize size) {
        long bytes() {
            return Integer.BYTES * size.pixelCount();
        }
    }

    /// What a frame blits: the raster, and the part of it to take.
    ///
    /// @param image  the pixels; the image the frame was given when no other
    ///               raster is better
    /// @param source the region of `image` that stands for what was asked for
    public record Drawn(Image image, PhysicalRect source) {
        public Drawn {
            Objects.requireNonNull(image, "image");
            Objects.requireNonNull(source, "source");
        }
    }

    private final long capacity;
    private final SequencedMap<Key, @Nullable Image> rasters = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<ScalableImage, SequencedMap<View, PhysicalSize>> pending = new HashMap<>();
    private final Map<ScalableImage, Double> nanosPerPixel = new WeakHashMap<>();
    private long held;

    ScalableRasters(long capacity) {
        this.capacity = capacity;
    }

    /// The process's rasters.
    public static ScalableRasters shared() {
        return SHARED;
    }

    /// What to blit for `source` of `image`, whose document is `document`, drawn
    /// over `deviceWidth` by `deviceHeight` device pixels.
    ///
    /// The whole image is drawn from a raster of exactly the device size, which
    /// the document places itself in. A part of it, a crop or a slice, is drawn
    /// from a raster of the whole at the scale the part is drawn at, and the
    /// part's rectangle scaled with it.
    public Drawn draw(
            Image image, ScalableImage document, PhysicalRect source, double deviceWidth, double deviceHeight) {
        var whole = source.equals(image.bounds());
        PhysicalSize target;
        if (whole) {
            target = sizeOf(deviceWidth, deviceHeight);
        } else {
            var scale = Math.max(deviceWidth / source.width(), deviceHeight / source.height());
            target = sizeOf(image.width() * scale, image.height() * scale);
        }
        if (target == null) {
            return new Drawn(image, source);
        }
        var raster = raster(document, target, image);
        if (raster == image) {
            return new Drawn(image, source);
        }
        return new Drawn(raster, whole ? raster.bounds() : scaled(source, image.size(), raster.size()));
    }

    /// Records what drawing `pixels` pixels of `document` took, the estimate the
    /// next raster of it is decided on.
    public void measured(ScalableImage document, long nanos, long pixels) {
        if (pixels > 0 && nanos >= 0) {
            synchronized (this) {
                nanosPerPixel.put(document, (double) nanos / pixels);
            }
        }
    }

    /// How many bytes of the budget are in use, for a test.
    synchronized long held() {
        return held;
    }

    /// How many rasters are kept, for a test.
    public synchronized int size() {
        return rasters.size();
    }

    /// Forgets every raster, for a test.
    public synchronized void clear() {
        rasters.clear();
        pending.clear();
        nanosPerPixel.clear();
        held = 0;
    }

    /// The raster of `document` at `target`, or the best there is while it is
    /// drawn elsewhere: `fallback` when there is nothing better.
    private Image raster(ScalableImage document, PhysicalSize target, Image fallback) {
        var key = new Key(document, target);
        var painting = PAINTING.isBound() ? PAINTING.get() : null;
        var view = painting == null ? new View(fallback, 0) : new View(painting.owner, painting.draw++);
        synchronized (this) {
            var waiting = pending.get(document);
            if (waiting != null) {
                waiting.remove(view);
            }
            if (target.equals(fallback.size())) {
                return fallback;
            }
            if (target.pixelCount() > capacity / Integer.BYTES) {
                return latest(document, fallback);
            }
            if (rasters.containsKey(key)) {
                var kept = rasters.get(key);
                return kept == null ? fallback : kept;
            }
            if (waiting != null) {
                waiting.put(view, target);
                return latest(document, fallback);
            }
            if (Goldberry.isUiThread() && !isCheap(document, target)) {
                waiting = new LinkedHashMap<>();
                waiting.put(view, target);
                pending.put(document, waiting);
                schedule(key, waiting);
                return latest(document, fallback);
            }
        }
        var drawn = render(document, target);
        keep(key, drawn);
        return drawn == null ? fallback : drawn;
    }

    private void schedule(Key key, SequencedMap<View, PhysicalSize> waiting) {
        var document = key.document();
        var _ = Goldberry.async(() -> render(document, key.size())).whenComplete((drawn, failure) -> {
            boolean wanted;
            synchronized (this) {
                if (pending.get(document) != waiting) {
                    return;
                }
                if (failure != null) {
                    pending.remove(document);
                    return;
                }
                wanted = waiting.values().removeIf(key.size()::equals);
                if (wanted) {
                    keep(key, drawn);
                }
                if (waiting.isEmpty()) {
                    pending.remove(document);
                } else {
                    schedule(new Key(document, waiting.firstEntry().getValue()), waiting);
                }
            }
            if (wanted) {
                PictureArrivals.arrived();
            }
        });
    }

    private boolean isCheap(ScalableImage document, PhysicalSize target) {
        var perPixel = nanosPerPixel.get(document);
        if (perPixel == null) {
            return target.pixelCount() <= UNMEASURED_SYNC_PIXELS;
        }
        return perPixel * target.pixelCount() <= SYNC_BUDGET_NANOS;
    }

    private @Nullable Image render(ScalableImage document, PhysicalSize target) {
        var started = System.nanoTime();
        try {
            var drawn = document.render(target);
            measured(document, System.nanoTime() - started, target.pixelCount());
            return target.equals(drawn.size()) ? drawn : null;
        } catch (RuntimeException e) {
            LOG.debug("a scalable image was not drawn at {}, so its natural raster is: {}", target, e.toString());
            return null;
        }
    }

    private synchronized void keep(Key key, @Nullable Image raster) {
        // Charge a failed request for its size without retaining a potentially larger fallback.
        if (!rasters.containsKey(key)) {
            held += key.bytes();
        }
        rasters.put(key, raster);
        while (held > capacity) {
            held -= rasters.pollFirstEntry().getKey().bytes();
        }
    }

    /// The raster of `document` drawn most recently, or `fallback`.
    private synchronized Image latest(ScalableImage document, Image fallback) {
        var latest = fallback;
        for (var entry : rasters.entrySet()) {
            if (entry.getKey().document() == document && entry.getValue() != null) {
                latest = entry.getValue();
            }
        }
        return latest;
    }

    /// The pixel size `width` by `height` device pixels round to, or null when
    /// either is not a positive, finite number.
    private static @Nullable PhysicalSize sizeOf(double width, double height) {
        if (!(width > 0) || !(height > 0) || !Double.isFinite(width) || !Double.isFinite(height)) {
            return null;
        }
        var w = Math.max(1, Math.round(width));
        var h = Math.max(1, Math.round(height));
        if (w > Integer.MAX_VALUE || h > Integer.MAX_VALUE) {
            return null;
        }
        return new PhysicalSize((int) w, (int) h);
    }

    /// `source`, a region of a raster of `from`, as the same region of one of
    /// `to`: outward to whole pixels, inside it, at least one pixel each way.
    static PhysicalRect scaled(PhysicalRect source, PhysicalSize from, PhysicalSize to) {
        var kx = (double) to.width() / from.width();
        var ky = (double) to.height() / from.height();
        var left = clamp((int) Math.floor(source.x() * kx + 1e-6), 0, to.width() - 1);
        var top = clamp((int) Math.floor(source.y() * ky + 1e-6), 0, to.height() - 1);
        var right = clamp((int) Math.ceil((source.x() + source.width()) * kx - 1e-6), left + 1, to.width());
        var bottom = clamp((int) Math.ceil((source.y() + source.height()) * ky - 1e-6), top + 1, to.height());
        return new PhysicalRect(left, top, right - left, bottom - top);
    }

    private static int clamp(int value, int low, int high) {
        return Math.max(low, Math.min(high, value));
    }
}
