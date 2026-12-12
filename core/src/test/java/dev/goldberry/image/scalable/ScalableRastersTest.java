package dev.goldberry.image.scalable;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.GoldberryTestAccess;
import dev.goldberry.css.image.StyleImages;
import dev.goldberry.image.Image;
import dev.goldberry.image.ScalableImage;
import dev.goldberry.render.backend.headless.HeadlessBackend;
import dev.goldberry.render.event.TestClock;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalRect;
import dev.goldberry.render.model.PhysicalSize;

@DisplayName("ScalableRasters")
class ScalableRastersTest {

    /// A document that draws an opaque grey raster of any size, and counts.
    private static class Grey implements ScalableImage {

        final AtomicInteger renders = new AtomicInteger();

        @Override
        public LogicalSize naturalSize() {
            return new LogicalSize(10, 10);
        }

        @Override
        public Image render(PhysicalSize size) {
            renders.incrementAndGet();
            var argb = new int[size.width() * size.height()];
            Arrays.fill(argb, 0xFF808080);
            return Image.ofArgb(size.width(), size.height(), argb);
        }
    }

    @Test
    @DisplayName("scales a crop outward to whole pixels, inside the raster")
    void scaled() {
        var from = new PhysicalSize(10, 10);
        assertAll(
                () -> assertEquals(
                        PhysicalRect.of(4, 0, 4, 6),
                        ScalableRasters.scaled(PhysicalRect.of(2, 0, 2, 3), from, new PhysicalSize(20, 20))),
                () -> assertEquals(
                        PhysicalRect.of(1, 1, 2, 2),
                        ScalableRasters.scaled(PhysicalRect.of(3, 3, 3, 3), from, new PhysicalSize(5, 5))),
                () -> assertEquals(
                        PhysicalRect.of(4, 4, 1, 1),
                        ScalableRasters.scaled(PhysicalRect.of(9, 9, 1, 1), from, new PhysicalSize(5, 5))));
    }

    @Test
    @DisplayName("keeps no more bytes than it is given, dropping the least recently drawn")
    void bounded() {
        var rasters = new ScalableRasters(3 * 4 * 20 * 20);
        var document = new Grey();
        var natural = document.render(new PhysicalSize(10, 10));
        for (var side = 11; side <= 20; side++) {
            rasters.draw(natural, document, natural.bounds(), side, side);
        }
        assertTrue(rasters.held() <= 3 * 4 * 20 * 20, "held " + rasters.held());
        var before = document.renders.get();
        rasters.draw(natural, document, natural.bounds(), 20, 20);
        assertEquals(before, document.renders.get(), "the most recent size is still kept");
        rasters.draw(natural, document, natural.bounds(), 11, 11);
        assertEquals(before + 1, document.renders.get(), "the oldest was dropped");
    }

    @Test
    void oversizedDrawsReuseASmallerRaster() {
        var rasters = new ScalableRasters(100);
        var document = new Grey();
        var natural = document.render(new PhysicalSize(2, 2));
        var cached = rasters.draw(natural, document, natural.bounds(), 5, 5).image();
        for (var side : List.of(20, 20, Integer.MAX_VALUE)) {
            assertSame(
                    cached,
                    rasters.draw(natural, document, natural.bounds(), side, side)
                            .image());
        }
        assertEquals(100, rasters.held());
        assertEquals(2, document.renders.get());
    }

    @Test
    void aRefusedDrawDoesNotCacheAnOversizedFallbackOrRetry() {
        var rasters = new ScalableRasters(100);
        var document = new Grey() {
            @Override
            public Image render(PhysicalSize size) {
                renders.incrementAndGet();
                throw new IllegalArgumentException("unsupported size");
            }
        };
        var image = Image.ofArgb(20, 20, new int[400]);
        for (var i = 0; i < 2; i++) {
            assertSame(
                    image, rasters.draw(image, document, image.bounds(), 4, 4).image());
        }
        assertEquals(1, document.renders.get());
        assertTrue(rasters.held() <= 100);
    }

    @Test
    @Timeout(10)
    void resizeKeepsOneBackgroundDrawAndTheLatestSizeOfEachView() throws InterruptedException {
        var rasters = new ScalableRasters(ScalableRasters.DEFAULT_CAPACITY);
        var started = new CountDownLatch(1);
        var release = new CompletableFuture<Void>();
        var widths = new ConcurrentLinkedQueue<Integer>();
        var document = new Grey() {
            @Override
            public Image render(PhysicalSize size) {
                widths.add(size.width());
                started.countDown();
                release.join();
                return super.render(size);
            }
        };
        var image = Image.ofArgb(1, 1, new int[1]);
        var backend = new HeadlessBackend();
        var loop = new TestClock().loopOver(backend);
        GoldberryTestAccess.install(backend, loop);
        var arrivals = new AtomicInteger();
        try (var _ = PictureArrivals.onArrival(arrivals::incrementAndGet)) {
            rasters.draw(image, document, image.bounds(), 300, 300);
            started.await();
            for (var width = 301; width <= 400; width++) {
                rasters.draw(image, document, image.bounds(), width, 300);
            }
            var other = new Object();
            for (var width : List.of(500, 600)) {
                ScalableRasters.paint(other, () -> {
                    rasters.draw(image, document, image.bounds(), width, 300);
                    rasters.draw(image, document, image.bounds(), 700, 300);
                });
            }
            release.complete(null);
            while (arrivals.get() < 3 && !Thread.currentThread().isInterrupted()) {
                backend.pumpEvents(_ -> {}, Duration.ofSeconds(1));
                loop.turnWhileHeld();
            }
            assertEquals(List.of(300, 400, 600, 700), List.copyOf(widths));
            assertEquals(3, arrivals.get());
            assertEquals(3, rasters.size());
        } finally {
            release.complete(null);
            GoldberryTestAccess.shutdown();
        }
    }

    @Test
    @DisplayName("answers the image itself for its own size, or a rectangle with no area")
    void itself() {
        var rasters = new ScalableRasters(ScalableRasters.DEFAULT_CAPACITY);
        var document = new Grey();
        var natural = document.render(new PhysicalSize(10, 10));
        var renders = document.renders.get();
        assertAll(
                () -> assertSame(
                        natural,
                        rasters.draw(natural, document, natural.bounds(), 10.2, 9.8)
                                .image()),
                () -> assertSame(
                        natural,
                        rasters.draw(natural, document, natural.bounds(), 0, 5).image()),
                () -> assertEquals(renders, document.renders.get()));
    }

    @Test
    @DisplayName("shares its arrivals with the stylesheet's pictures, and tells the listeners")
    void arrivals() {
        var heard = new AtomicInteger();
        Runnable listener = heard::incrementAndGet;
        var first = PictureArrivals.onArrival(listener);
        try (var _ = PictureArrivals.onArrival(() -> {
                    throw new IllegalStateException("closed window");
                });
                var _ = StyleImages.onArrival(listener)) {
            first.close();
            first.close();
            var before = PictureArrivals.generation();
            PictureArrivals.arrived();
            assertAll(
                    () -> assertEquals(before + 1, PictureArrivals.generation()),
                    () -> assertEquals(PictureArrivals.generation(), StyleImages.generation()),
                    () -> assertEquals(1, heard.get()));
        }
    }
}
