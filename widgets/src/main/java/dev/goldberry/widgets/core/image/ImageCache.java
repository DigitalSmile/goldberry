package dev.goldberry.widgets.core.image;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

import dev.goldberry.image.Image;

/// The shared loader's memory: at most one decode per [ImageSource#key()], and a
/// ceiling on the pixels kept.
///
/// **A source with no key is not remembered at all.** That is [ImageSource.Decoded]:
/// pixels the application already holds, which have no decode to share and which
/// this map has no business outliving.
///
/// **It holds futures, not images**, so two views asking for one file in the
/// same frame share one decode rather than racing two. A load that fails is
/// forgotten when it fails, so a file that appears later is read again.
///
/// **A region is cut from its sheet's entry.** An [ImageSource.Region] is never
/// read itself: its sheet is loaded under the sheet's own key, so every sprite
/// of one sheet shares the sheet's one decode, and the region's cut is kept
/// under its own key beside it.
///
/// Bounded by bytes rather than by count, because a count treats a 16×16 icon
/// and a 6000×4000 photograph as the same cost. Least recently used goes first;
/// a load still in flight counts nothing, since nobody knows its size yet.
///
/// Confined to one thread at a time by its own lock: views ask on the UI thread
/// and loads complete there too, so the lock is uncontended, and it is here so
/// that a view built on another thread is not a corruption.
final class ImageCache implements ImageLoader {

    /// 256 MiB of premultiplied pixels — about forty 4K photographs.
    static final long DEFAULT_CAPACITY = 256L * 1024 * 1024;

    static final ImageCache SHARED = new ImageCache(DEFAULT_CAPACITY, ImageLoader::run);

    private final long capacity;
    private final Function<ImageSource, CompletableFuture<Image>> runner;
    private final Map<String, CompletableFuture<Image>> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long held;

    ImageCache(long capacity, Function<ImageSource, CompletableFuture<Image>> runner) {
        this.capacity = capacity;
        this.runner = runner;
    }

    @Override
    public CompletableFuture<Image> load(ImageSource source) {
        var key = source.key();
        if (key == null) {
            // A source with nothing to remember -- an image the application already
            // holds. Nothing to decode, so nothing for a second view to share, and
            // an entry for it would pin an object this cache does not own for as
            // long as the process runs. See [ImageSource#key()].
            return runner.apply(source);
        }
        if (source instanceof ImageSource.Region(var sheet, var rect)) {
            return remember(key, () -> load(sheet).thenApply(image -> image.cropped(rect)));
        }
        return remember(key, () -> runner.apply(source));
    }

    /// The entry under `key`, or a new one started by `work`.
    private CompletableFuture<Image> remember(String key, Supplier<CompletableFuture<Image>> work) {
        CompletableFuture<Image> started;
        synchronized (this) {
            var existing = entries.get(key);
            if (existing != null) {
                return existing.copy();
            }
            started = new CompletableFuture<>();
            entries.put(key, started);
        }
        var _ = work.get().whenComplete((image, failure) -> {
            synchronized (this) {
                if (failure != null) {
                    entries.remove(key, started);
                } else if (entries.get(key) == started) {
                    held += bytes(image);
                    evict(key);
                }
            }
            if (failure != null) {
                started.completeExceptionally(failure);
            } else {
                started.complete(image);
            }
        });
        return started.copy();
    }

    /// How many bytes the finished entries hold.
    synchronized long held() {
        return held;
    }

    /// How many keys are remembered, finished or not.
    synchronized int size() {
        return entries.size();
    }

    private void evict(String keep) {
        var iterator = entries.entrySet().iterator();
        while (held > capacity && iterator.hasNext()) {
            var entry = iterator.next();
            var future = entry.getValue();
            if (entry.getKey().equals(keep) || !future.isDone() || future.isCompletedExceptionally()) {
                continue;
            }
            held -= bytes(future.join());
            iterator.remove();
        }
    }

    private static long bytes(Image image) {
        return 4L * image.width() * image.height();
    }
}
