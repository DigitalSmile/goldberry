package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.HEIGHT;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.PAIRS;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.RESIZED_HEIGHT;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.RESIZED_WIDTH;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.WARMUP;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.WIDTH;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.allocationCounter;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.measure;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.median;
import static dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.millis;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import dev.goldberry.html.litehtml.LitehtmlBatchBenchmark.FrameSample;

/// Compares per-document text width memoization across three offline documents.
class LitehtmlWidthBenchmark {

    @Test
    void firstRenderAndRetainedResize() throws Throwable {
        var library = LitehtmlProbe.library();
        var allocation = allocationCounter();
        System.out.printf(
                Locale.ROOT,
                "Offline documents %dx%d to %dx%d | %d warmup pairs and %d measured pairs per document%n",
                WIDTH,
                HEIGHT,
                RESIZED_WIDTH,
                RESIZED_HEIGHT,
                WARMUP,
                PAIRS);
        System.out.println("Both paths batch paint. Allocation measures Java heap bytes on the benchmark thread.");
        for (var fixture : List.of("report", "article", "invoice")) {
            var html = LitehtmlProbe.resource(fixture + ".html");
            var css = LitehtmlProbe.resource(fixture + ".css");
            var uncachedRuns = new ArrayList<List<FrameSample>>(PAIRS);
            var memoRuns = new ArrayList<List<FrameSample>>(PAIRS);
            try (var probe = new LitehtmlProbe(library, html, css)) {
                for (int pair = 0; pair < WARMUP + PAIRS; pair++) {
                    var memoFirst = (pair & 1) != 0;
                    var first = measure(probe, true, memoFirst, allocation);
                    var second = measure(probe, true, !memoFirst, allocation);
                    var uncached = memoFirst ? second : first;
                    var memo = memoFirst ? first : second;
                    for (int frame = 0; frame < uncached.size(); frame++) {
                        var baseline = uncached.get(frame);
                        var candidate = memo.get(frame);
                        assertEquals(baseline.badgePixel(), candidate.badgePixel());
                        assertEquals(
                                baseline.transport().paintRows(),
                                candidate.transport().paintRows());
                        assertEquals(
                                baseline.widths().attempts(), candidate.widths().attempts());
                    }
                    if (pair >= WARMUP) {
                        uncachedRuns.add(uncached);
                        memoRuns.add(memo);
                    }
                }
            }
            System.out.println(fixture);
            report(
                    "first render / uncached",
                    uncachedRuns.stream().map(List::getFirst).toList());
            report("first render / memo", memoRuns.stream().map(List::getFirst).toList());
            report(
                    "retained resize / uncached",
                    uncachedRuns.stream().map(List::getLast).toList());
            report(
                    "retained resize / memo",
                    memoRuns.stream().map(List::getLast).toList());
        }
    }

    private static void report(String label, List<FrameSample> samples) {
        long allocated = median(samples, FrameSample::allocatedBytes);
        var bytes = allocated < 0 ? "unavailable" : allocated + " B";
        var sample = samples.getFirst();
        var widths = sample.widths();
        System.out.printf(
                Locale.ROOT,
                "%-27s | total %.3f ms | before draw %.3f ms | Java allocation %s%n",
                label,
                millis(median(samples, FrameSample::totalNanos)),
                millis(median(samples, FrameSample::layoutNanos)),
                bytes);
        System.out.printf(
                Locale.ROOT,
                "  %,d widths (%,d hits, %,d host calls), %,d entries (%,d key B) | %,d synchronous lookup calls%n",
                widths.attempts(),
                widths.hits(),
                widths.attempts() - widths.hits(),
                widths.entries(),
                widths.keyBytes(),
                sample.transport().lookupCallbacks());
    }
}
