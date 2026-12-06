package dev.goldberry.html.litehtml;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToLongFunction;

import com.sun.management.ThreadMXBean;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import dev.goldberry.paint.TestFrames;

/// Compares immediate and batched draw delivery on the same litehtml report.
class LitehtmlBatchBenchmark {

    static final int WIDTH = 800;
    static final int HEIGHT = 840;
    static final int RESIZED_WIDTH = 480;
    static final int RESIZED_HEIGHT = 960;
    static final int WARMUP = 8;
    static final int PAIRS = 24;

    @Test
    void firstRenderAndRetainedResize() throws Throwable {
        var library = LitehtmlProbe.library();
        var html = LitehtmlProbe.resource("report.html");
        var css = LitehtmlProbe.resource("report.css");
        var allocation = allocationCounter();
        var immediateRuns = new ArrayList<List<FrameSample>>(PAIRS);
        var batchedRuns = new ArrayList<List<FrameSample>>(PAIRS);
        try (var probe = new LitehtmlProbe(library, html, css)) {
            for (int pair = 0; pair < WARMUP + PAIRS; pair++) {
                var batchedFirst = (pair & 1) != 0;
                var first = measure(probe, batchedFirst, false, allocation);
                var second = measure(probe, !batchedFirst, false, allocation);
                var immediate = batchedFirst ? second : first;
                var batched = batchedFirst ? first : second;
                for (int frame = 0; frame < immediate.size(); frame++) {
                    var baseline = immediate.get(frame);
                    var candidate = batched.get(frame);
                    assertEquals(baseline.badgePixel(), candidate.badgePixel());
                    assertEquals(
                            baseline.transport().paintRows(),
                            candidate.transport().paintRows());
                    assertEquals(
                            baseline.transport().lookupCallbacks(),
                            candidate.transport().lookupCallbacks());
                }
                if (pair >= WARMUP) {
                    immediateRuns.add(immediate);
                    batchedRuns.add(batched);
                }
            }
        }

        System.out.printf(
                Locale.ROOT,
                "Offline report %dx%d to %dx%d | %d warmup pairs, %d measured pairs, medians%n",
                WIDTH,
                HEIGHT,
                RESIZED_WIDTH,
                RESIZED_HEIGHT,
                WARMUP,
                PAIRS);
        System.out.println("Allocation measures Java heap bytes on the benchmark thread. Pixel reads follow timing.");
        report(
                "first render / immediate",
                immediateRuns.stream().map(List::getFirst).toList());
        report(
                "first render / batched",
                batchedRuns.stream().map(List::getFirst).toList());
        report(
                "retained resize / immediate",
                immediateRuns.stream().map(List::getLast).toList());
        report(
                "retained resize / batched",
                batchedRuns.stream().map(List::getLast).toList());
    }

    static List<FrameSample> measure(
            LitehtmlProbe probe, boolean batched, boolean memo, @Nullable ThreadMXBean allocation) throws Throwable {
        var observer = new Measurement(allocation);
        probe.renderFrames(WIDTH, HEIGHT, RESIZED_WIDTH, RESIZED_HEIGHT, batched, memo, observer);
        assertEquals(2, observer.samples.size());
        return observer.samples;
    }

    static @Nullable ThreadMXBean allocationCounter() {
        if (ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean
                && bean.isThreadAllocatedMemorySupported()
                && bean.isThreadAllocatedMemoryEnabled()) {
            return bean;
        }
        return null;
    }

    private static void report(String label, List<FrameSample> samples) {
        long allocated = median(samples, FrameSample::allocatedBytes);
        var bytes = allocated < 0 ? "unavailable" : allocated + " B";
        var transport = samples.getFirst().transport();
        System.out.printf(
                Locale.ROOT,
                "%-27s | total %.3f ms | before draw %.3f ms | draw and delivery %.3f ms | replay %.3f ms | Java"
                        + " allocation %s%n",
                label,
                millis(median(samples, FrameSample::totalNanos)),
                millis(median(samples, FrameSample::layoutNanos)),
                millis(median(samples, FrameSample::drawNanos)),
                millis(median(samples, FrameSample::replayNanos)),
                bytes);
        System.out.printf(
                Locale.ROOT,
                "  %,d paint rows across %,d calls (%,d B, %,d batches) | %,d lookup calls (%,d B)%n",
                transport.paintRows(),
                transport.paintCallbacks(),
                transport.paintBytes(),
                transport.batches(),
                transport.lookupCallbacks(),
                transport.lookupBytes());
    }

    static long median(List<FrameSample> samples, ToLongFunction<FrameSample> measure) {
        var values = samples.stream().mapToLong(measure).sorted().toArray();
        return (values[(values.length - 1) / 2] + values[values.length / 2]) / 2;
    }

    static double millis(long nanos) {
        return nanos / 1_000_000.0;
    }

    private static final class Measurement implements DocumentPaint.Observer {

        private final long thread = Thread.currentThread().threadId();
        private final @Nullable ThreadMXBean allocation;
        private final List<FrameSample> samples = new ArrayList<>(2);
        private long began;
        private long ready;
        private long allocatedBefore;
        private int width;
        private int height;

        private Measurement(@Nullable ThreadMXBean allocation) {
            this.allocation = allocation;
        }

        @Override
        public void begin(int width, int height) {
            this.width = width;
            this.height = height;
            allocatedBefore = allocated();
            began = System.nanoTime();
        }

        @Override
        public void ready() {
            ready = System.nanoTime();
        }

        @Override
        public void end(DocumentPaint paint) {
            long replay = System.nanoTime();
            var target = TestFrames.of(width, height, 1, 0);
            try {
                paint.replay(target.frame());
            } finally {
                target.end();
            }
            long ended = System.nanoTime();
            long allocatedAfter = allocated();
            samples.add(new FrameSample(
                    ready - began,
                    replay - ready,
                    ended - replay,
                    allocatedBefore < 0 || allocatedAfter < 0 ? -1 : allocatedAfter - allocatedBefore,
                    target.pixel(width - 21, 17),
                    paint.transport(),
                    paint.widthStats()));
        }

        private long allocated() {
            return allocation == null ? -1 : allocation.getThreadAllocatedBytes(thread);
        }
    }

    record FrameSample(
            long layoutNanos,
            long drawNanos,
            long replayNanos,
            long allocatedBytes,
            int badgePixel,
            DocumentPaint.Transport transport,
            DocumentPaint.WidthStats widths) {

        long totalNanos() {
            return layoutNanos + drawNanos + replayNanos;
        }
    }
}
