package dev.goldberry.widgets.core.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.image.Image;
import dev.goldberry.image.ImageAddress;
import dev.goldberry.junit.DrivenRuntime;
import dev.goldberry.junit.ImageResources;
import dev.goldberry.render.model.PhysicalRect;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.widgets.core.image.style.SharedStyleImages;

/// The shared loader's memory: a source decoded once is handed to every view
/// that asks for it.
class ImageCacheTest {

    private final List<String> started = new ArrayList<>();
    private final Map<String, CompletableFuture<Image>> pending = new HashMap<>();

    private ImageCache cache(long capacity) {
        return new ImageCache(capacity, source -> {
            started.add(source.key());
            var future = new CompletableFuture<Image>();
            pending.put(source.key(), future);
            return future;
        });
    }

    private static ImageSource named(String key) {
        return ImageSource.supplied(key, () -> {
            throw new AssertionError("the runner is replaced in this test");
        });
    }

    private static Image square(int side) {
        return Image.ofArgb(side, side, new int[side * side]);
    }

    @Test
    @DisplayName("canceling a request leaves the one decode available to other views")
    void oneDecodePerKey() {
        var cache = cache(4);

        var first = cache.load(named("a"));
        var second = cache.load(named("a"));
        var third = cache.load(named("a"));
        assertTrue(first.cancel(false));
        assertTrue(second.cancel(false));
        var pixels = square(1);
        pending.get("a").complete(pixels);

        assertSame(pixels, third.resultNow());
        assertSame(pixels, cache.load(named("a")).resultNow());
        assertEquals(List.of("a"), started);
        cache.load(named("b"));
        pending.get("b").complete(square(1));
        assertEquals(4, cache.held(), "the first image was evicted");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 255})
    void classpathImagesAndStylesShareOnlyWithinOneLoader(int first) {
        var styles = new SharedStyleImages();
        var sheet = ImageAddress.parse("classpath:logo.gif");
        var region = ImageAddress.parse("classpath:logo.gif#xywh=1,0,1,1");
        var missing = new ImageResources(-1);
        assertTrue(missing.asContext(() -> styles.load(sheet)).isCompletedExceptionally());
        for (var red : List.of(first, 255 - first)) {
            var loader = new ImageResources(red);
            for (var address : List.of(sheet, region)) {
                var source = ImageSource.parse(address.toString(), loader);
                assertNotEquals(ImageSource.parse(address.toString(), missing), source);
                var image = ImageLoader.shared().load(source).resultNow();
                assertEquals(0xff000000 | (red << 16), image.argb(0, 0));
                assertSame(image, loader.asContext(() -> styles.load(address)).resultNow());
            }
        }
        assertTrue(missing.asContext(() -> styles.load(region)).isCompletedExceptionally());
    }

    @Test
    void classesWithTheSameNameCanAnchorDifferentResources() throws Exception {
        var urls = new URL[] {getClass().getProtectionDomain().getCodeSource().getLocation()};
        try (var a = new URLClassLoader(urls, null);
                var b = new URLClassLoader(urls, null)) {
            var name = getClass().getName();
            var first = ImageSource.resource(a.loadClass(name), "logo.gif");
            var second = ImageSource.resource(b.loadClass(name), "logo.gif");
            var cache = cache(100);
            cache.load(first);
            cache.load(second);
            cache.load(ImageSource.resource(a.loadClass(name), "logo.gif"));
            assertEquals(2, started.size(), "each anchor starts one decode, even when revisited");
        }
    }

    @Test
    void bytesOwnTheirContents() {
        var input = new ImageResources(255).gif();
        var value = new ImageSource.Bytes(input);
        var copy = (ImageSource.Bytes) ImageSource.bytes(input);
        var key = value.key();
        var hash = value.hashCode();
        input[0] = 0;
        value.data()[0] = 0;
        copy.data()[0] = 0;
        assertEquals(value, copy);
        for (var source : List.of(value, copy)) {
            assertEquals(key, source.key());
            assertEquals(hash, source.hashCode());
            assertEquals(0xffff0000, source.load().argb(0, 0));
        }
    }

    @Test
    @DisplayName("a failed load is forgotten, so a file that appears later is read again")
    void failureIsForgotten() {
        var cache = cache(1 << 20);
        var first = cache.load(named("missing"));

        pending.get("missing").completeExceptionally(new IllegalStateException("no such file"));
        var second = cache.load(named("missing"));

        assertTrue(first.isCompletedExceptionally());
        assertNotSame(first, second);
        assertEquals(List.of("missing", "missing"), started);
    }

    @Test
    @Timeout(10)
    void runtimeShutdownLetsTheSharedLoaderRetryAnUnfinishedImage() throws InterruptedException {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var source = ImageSource.supplied("unfinished-at-shutdown", () -> {
            if (calls.incrementAndGet() == 1) {
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return square(1);
        });
        var loader = ImageLoader.shared();
        var runtime = DrivenRuntime.install();
        CompletableFuture<Image> first;
        try {
            first = loader.load(source);
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } finally {
            runtime.shutdown();
            release.countDown();
        }

        assertTrue(first.isCompletedExceptionally());
        var next = loader.load(source);
        assertNotSame(first, next);
        assertTrue(next.isDone());
        assertEquals(new PhysicalSize(1, 1), next.join().size());
        assertEquals(2, calls.get());
    }

    @Test
    @DisplayName("past its capacity in bytes, the least recently used picture goes first")
    void evictsByBytes() {
        var cache = cache(3 * 4L * 10 * 10);
        for (var key : List.of("a", "b", "c")) {
            cache.load(named(key));
            pending.get(key).complete(square(10));
        }
        cache.load(named("a"));

        cache.load(named("d"));
        pending.get("d").complete(square(10));

        assertEquals(3 * 400L, cache.held());
        cache.load(named("b"));
        assertEquals(List.of("a", "b", "c", "d", "b"), started, "b was evicted; a was used more recently");
    }

    @Test
    @DisplayName("a picture larger than the whole cache is kept for the view that asked")
    void oversizedIsKept() {
        var cache = cache(100);
        var future = cache.load(named("huge"));

        pending.get("huge").complete(square(20));

        assertTrue(future.isDone());
        assertEquals(1, cache.size());
    }

    @Nested
    @DisplayName("regions of one sheet")
    class Regions {

        @Test
        @DisplayName("two regions of one sheet share the sheet's one decode")
        void oneDecodePerSheet() {
            var cache = cache(1 << 20);
            var sheet = named("kit");

            var left = cache.load(ImageSource.region(sheet, PhysicalRect.of(0, 0, 4, 4)));
            var region = ImageSource.region(sheet, PhysicalRect.of(4, 0, 4, 4));
            var right = cache.load(region);
            assertTrue(cache.load(region).cancel(false));
            pending.get("kit").complete(Image.ofArgb(8, 4, new int[32]));

            assertEquals(List.of("kit"), started, "the sheet is read once, under its own key");
            assertEquals(new PhysicalSize(4, 4), left.resultNow().size());
            assertEquals(new PhysicalSize(4, 4), right.resultNow().size());
            assertSame(right.resultNow(), cache.load(region).resultNow());
            assertEquals(List.of("kit"), started);
        }

        @Test
        @DisplayName("a sheet already decoded hands a region over at once")
        void sheetAlreadyThere() {
            var cache = cache(1 << 20);
            var sheet = named("kit");
            cache.load(sheet);
            pending.get("kit").complete(Image.ofArgb(8, 4, new int[32]));

            var region = cache.load(ImageSource.region(sheet, PhysicalRect.of(2, 1, 3, 2)));

            assertTrue(region.isDone());
            assertEquals(new PhysicalSize(3, 2), region.join().size());
        }

        @Test
        @DisplayName("a region off the edge of its sheet fails, and is forgotten")
        void offTheEdge() {
            var cache = cache(1 << 20);
            var sheet = named("kit");

            var region = cache.load(ImageSource.region(sheet, PhysicalRect.of(6, 0, 4, 4)));
            pending.get("kit").complete(Image.ofArgb(8, 4, new int[32]));

            assertTrue(region.isCompletedExceptionally());
            assertEquals(1, cache.size(), "the sheet is kept, the bad region is not");
        }

        @Test
        @DisplayName("its key is the sheet's and the rectangle, as markup writes it")
        void key() {
            assertEquals(
                    "file:" + Path.of("kit.png").toAbsolutePath().normalize() + "#xywh=29,36,718,306",
                    ImageSource.region(ImageSource.file(Path.of("kit.png")), PhysicalRect.of(29, 36, 718, 306))
                            .key());
        }
    }

    @Nested
    @DisplayName("an image the application already holds")
    class AlreadyDecoded {

        private ImageCache passThrough() {
            return new ImageCache(1 << 20, source -> CompletableFuture.completedFuture(source.load()));
        }

        /// `Decoded.key()` was `"decoded:" + System.identityHashCode(image)`, and an
        /// identity hash is not unique — the JVM promises only that it does not
        /// change, not that no two objects share one. Two application images under
        /// one key would hand the second view the first one's picture. There is no
        /// key at all now, so there is nothing for two of them to collide in.
        @Test
        @DisplayName("is never confused with another one")
        void everyImageIsItself() {
            var cache = passThrough();
            var first = square(4);
            var second = square(8);

            assertSame(first, cache.load(ImageSource.of(first)).join());
            assertSame(second, cache.load(ImageSource.of(second)).join());
        }

        /// The cache is one map for the process, and an entry in it lives until
        /// enough other pictures push it out. An `Image` the application made and
        /// showed once has no business being held there: there is no decode to
        /// share, because [ImageSource.Decoded#load] hands back what it was given.
        @Test
        @DisplayName("is not kept in a cache that outlives the view showing it")
        void nothingIsPinned() {
            var cache = passThrough();

            cache.load(ImageSource.of(square(10)));

            assertEquals(0, cache.size(), "an image in hand was remembered");
            assertEquals(0L, cache.held());
        }
    }
}
