package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.paint.TestFrames;

class LitehtmlProbeTest {

    private static final int WIDTH = 256;
    private static final int HEIGHT = 192;
    private static final int REPORT_WIDTH = 800;
    private static final int REPORT_HEIGHT = 840;
    private static final int RESIZED_WIDTH = 480;
    private static final int RESIZED_HEIGHT = 960;
    private static final String RESIZE_RULE = "<style>@media (max-width: 600px) { p { color: #0000ff; } }</style>";

    @Test
    void buildsLayoutInLitehtmlAndPaintsItInGoldberry() throws Throwable {
        try (var probe = new LitehtmlProbe(LitehtmlProbe.library(), resource("fixture.html"), resource("fixture.css"));
                var paint = new DocumentPaint(null, LitehtmlProbe.FIXTURE_IMAGES)) {
            probe.render(WIDTH, HEIGHT, paint);
            assertTrue(paint.calls("FONT") >= 3, "layout must ask Goldberry for font metrics");
            assertTrue(paint.calls("WIDTH") > 0, "layout must ask Goldberry for text widths");
            assertTrue(paint.calls("TEXT") > 0, "drawing must emit glyph runs");
            assertTrue(paint.calls("BORDER") > 0, "drawing must emit a border");
            assertTrue(paint.calls("LINEAR") > 0, "drawing must emit a linear gradient");
            assertTrue(paint.calls("IMAGE") > 0, "drawing must emit an image");
            assertTrue(paint.nestedRoundedClips() > 0, "drawing must nest two rounded clip callbacks");
            assertEquals(Set.of("fixture.css"), paint.stylesheets());
            assertEquals(Set.of("fixture-image"), paint.requestedImages());

            var target = TestFrames.of(WIDTH, HEIGHT, 1, 0);
            try {
                paint.replay(target.frame());
            } finally {
                target.end();
            }
            verifyPixels(target);
        }
    }

    @Test
    void batchedPaintMatchesCallbacksAtFirstRenderAndAfterResize() throws Throwable {
        try (var probe = new LitehtmlProbe(LitehtmlProbe.library(), resource("report.html"), resource("report.css"))) {
            var immediate = frames(probe, false, false);
            var batched = frames(probe, true, false);
            assertEquals(2, immediate.size());
            assertEquals(2, batched.size());

            var first = immediate.getFirst();
            var resized = immediate.getLast();
            assertEquals(0xff25756a, first.pixels()[17 * REPORT_WIDTH + REPORT_WIDTH - 21]);
            assertEquals(0xff27558a, resized.pixels()[17 * RESIZED_WIDTH + RESIZED_WIDTH - 21]);
            assertEquals(1, first.cssLoads(), "first render imports the report CSS");
            assertEquals(0, resized.cssLoads(), "resize retains the parsed stylesheet");

            for (int i = 0; i < immediate.size(); i++) {
                var baseline = immediate.get(i);
                var batch = batched.get(i);
                assertArrayEquals(baseline.pixels(), batch.pixels(), "frame " + i);
                assertEquals(baseline.cssLoads(), batch.cssLoads());
                assertTrue(baseline.transport().paintRows() > 1);
                assertEquals(
                        baseline.transport().paintRows(), baseline.transport().paintCallbacks());
                assertEquals(0, baseline.transport().batches());
                assertEquals(1, batch.transport().paintCallbacks());
                assertEquals(1, batch.transport().batches());
                assertEquals(baseline.transport().paintRows(), batch.transport().paintRows());
                assertEquals(
                        baseline.transport().lookupCallbacks(),
                        batch.transport().lookupCallbacks());
                assertEquals(
                        baseline.transport().lookupBytes(), batch.transport().lookupBytes());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"report", "article", "invoice"})
    void memoizedWidthsPreservePixelsAndReduceHostLookups(String fixture) throws Throwable {
        try (var probe =
                new LitehtmlProbe(LitehtmlProbe.library(), resource(fixture + ".html"), resource(fixture + ".css"))) {
            var direct = frames(probe, true, false);
            var memoized = frames(probe, true, true);
            for (int i = 0; i < direct.size(); i++) {
                var baseline = direct.get(i);
                var candidate = memoized.get(i);
                assertArrayEquals(baseline.pixels(), candidate.pixels(), "frame " + i);
                assertEquals(0, baseline.widths().hits());
                assertEquals(0, baseline.widths().entries());
                assertEquals(baseline.widths().attempts(), candidate.widths().attempts());
                assertTrue(candidate.widths().hits() > 0);
                assertEquals(
                        baseline.transport().lookupCallbacks()
                                - candidate.widths().hits(),
                        candidate.transport().lookupCallbacks());
            }
            if (fixture.equals("article")) {
                var resizedWidths = memoized.getLast().widths();
                assertTrue(resizedWidths.attempts() > resizedWidths.hits(), "narrow headings require new widths");
            }
        }
    }

    @Test
    void memoRetainsExactWidthsAcrossResizeAndStartsOverForANewDocument() throws Throwable {
        var words = "measurement ".repeat(90);
        var html = RESIZE_RULE + "<body><p style='font-size:12px'>" + words + "</p><p style='font-size:28px'>" + words
                + "</p></body>";
        try (var probe = new LitehtmlProbe(LitehtmlProbe.library(), html, "")) {
            var direct = frames(probe, true, false);
            var memoized = frames(probe, true, true);
            for (int i = 0; i < direct.size(); i++) {
                assertArrayEquals(direct.get(i).pixels(), memoized.get(i).pixels());
            }
            var first = memoized.getFirst().widths();
            var resized = memoized.getLast().widths();
            assertTrue(first.attempts() > first.hits(), "the document starts with a cold memo");
            assertTrue(resized.hits() > 0, "resize reuses text from the same document");
            assertEquals(resized.attempts(), resized.hits(), "the resize measures only known text and sizes");
            assertEquals(first, frames(probe, true, true).getFirst().widths());
        }
    }

    @Test
    void memoCapsEntriesAndFallsBackToDirectLookupsWhenFull() throws Throwable {
        var html = new StringBuilder(RESIZE_RULE).append("<body><p>");
        for (int i = 0; i < 4200; i++) {
            html.append("word").append(i).append(' ');
        }
        html.append("</p></body>");
        try (var probe = new LitehtmlProbe(LitehtmlProbe.library(), html.toString(), "")) {
            var memoized = frames(probe, true, true);
            var first = memoized.getFirst().widths();
            var resized = memoized.getLast().widths();
            assertEquals(4096, first.entries());
            assertEquals(first.entries(), resized.entries());
            assertEquals(first.keyBytes(), resized.keyBytes());
            assertTrue(first.keyBytes() <= 512 * 1024);
            assertTrue(resized.attempts() > resized.hits(), "the full memo still lets new widths reach the host");
        }
    }

    @Test
    void batchFramingPreservesTextWhitespaceAndRejectsTruncation() {
        var text = "TEXT\t10\t20\t16\t4281258000\tline one\nline two\tindented";
        var encoded = text.getBytes(StandardCharsets.UTF_8);
        var wire = ByteBuffer.allocate(Integer.BYTES + encoded.length)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(encoded.length)
                .put(encoded);
        var bytes = MemorySegment.ofArray(wire.array());
        var messages = new ArrayList<String>();
        DocumentPaint.decodeBatch(bytes, messages::add);
        assertEquals(List.of(text), messages);
        assertThrows(
                IllegalArgumentException.class, () -> DocumentPaint.decodeBatch(bytes.asSlice(0, 3), messages::add));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentPaint.decodeBatch(bytes.asSlice(0, bytes.byteSize() - 1), messages::add));
        assertEquals(List.of(text), messages);
    }

    private static List<FrameSnapshot> frames(LitehtmlProbe probe, boolean batched, boolean memo) throws Throwable {
        var results = new ArrayList<FrameSnapshot>();
        probe.renderFrames(
                REPORT_WIDTH,
                REPORT_HEIGHT,
                RESIZED_WIDTH,
                RESIZED_HEIGHT,
                batched,
                memo,
                new DocumentPaint.Observer() {
                    private int width;
                    private int height;

                    @Override
                    public void begin(int width, int height) {
                        assertEquals(results.isEmpty() ? REPORT_WIDTH : RESIZED_WIDTH, width);
                        assertEquals(results.isEmpty() ? REPORT_HEIGHT : RESIZED_HEIGHT, height);
                        this.width = width;
                        this.height = height;
                    }

                    @Override
                    public void ready() {}

                    @Override
                    public void end(DocumentPaint paint) {
                        var target = TestFrames.of(width, height, 1, 0);
                        try {
                            paint.replay(target.frame());
                        } finally {
                            target.end();
                        }
                        var buffer = target.buffer();
                        var packed = buffer.pixels()
                                .duplicate()
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .asIntBuffer();
                        var stride = buffer.stride() / Integer.BYTES;
                        var pixels = new int[width * height];
                        for (int row = 0; row < height; row++) {
                            packed.get(row * stride, pixels, row * width, width);
                        }
                        results.add(
                                new FrameSnapshot(pixels, paint.transport(), paint.widthStats(), paint.calls("CSS")));
                    }
                });
        return results;
    }

    private record FrameSnapshot(
            int[] pixels, DocumentPaint.Transport transport, DocumentPaint.WidthStats widths, int cssLoads) {}

    private static void verifyPixels(TestFrames.Target target) {
        assertEquals(0xfff7f9fc, target.pixel(248, 180), "body fill");
        assertEquals(0xff264653, target.pixel(17, 86), "image stays inside the outer border");
        assertEquals(0xfff7f9fc, target.pixel(19, 51), "image stays out of the outer rounded corner");
        assertEquals(0xffdce5ed, target.pixel(129, 117), "inner rounded corner shows the outer fill");
        assertEquals(0xffdce5ed, target.pixel(145, 90), "image stays within the inner clip");
        assertTrue(
                countPixels(target, LitehtmlProbe.CHECKER_A, 25, 55, 125, 110) > 40
                        && countPixels(target, LitehtmlProbe.CHECKER_B, 25, 55, 125, 110) > 40,
                "the host image's checker colors appear inside the clips");
        assertTrue(countPixels(target, 0xff102030, 15, 10, 241, 46) > 12, "Goldberry-painted text");

        var left = target.pixel(20, 154);
        var right = target.pixel(212, 154);
        assertTrue(((left >>> 16) & 255) > ((right >>> 16) & 255) + 60, "gradient red falls to the right");
        assertTrue((right & 255) > (left & 255) + 60, "gradient blue rises to the right");
    }

    private static int countPixels(TestFrames.Target target, int color, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                if (target.pixel(x, y) == color) {
                    count++;
                }
            }
        }
        return count;
    }
}
