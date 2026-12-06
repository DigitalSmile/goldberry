package dev.goldberry.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.assets.BundledFont;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.text.bidi.Directionality;
import dev.goldberry.text.font.Font;

class ParagraphInlineTest {

    private record Placement(double x, double baseline) {}

    @Test
    void inlineObjectSharesTheTextBaselineAndReservesSpaceBelowIt() {
        RendererRequirement.enforce();
        var top = 3;
        var ink = 0xff0055aa;
        for (var size : new int[] {16, 26}) {
            try (var font = Font.bundled(BundledFont.UI, size)) {
                var width = 1.5 * size;
                var ascent = 1.2 * size;
                var descent = 0.6 * size;
                var placements = new ArrayList<Placement>(1);
                var object = Paragraph.inline(
                        font, width, ascent, descent, Directionality.LTR, (frame, x, baseline, argb) -> {
                            placements.add(new Placement(x, baseline));
                            frame.fillRect((float) x, (float) baseline, (float) width, (float) descent, argb);
                        });
                var paragraph = Paragraph.join(List.of(Paragraph.of(font, "A "), object, Paragraph.of(font, " B")));
                var layout = paragraph.layout(200);
                var line = layout.lines().getFirst();

                assertEquals(1, layout.lineCount());
                assertEquals(ascent, paragraph.ascentOf(line), 0.01);
                assertEquals(ascent + descent, layout.height(), 0.01);
                assertEquals(width, paragraph.widthBetween(2, 3), 0.01);
                assertTrue(paragraph.layout(width + 1).lineCount() > 1);

                var target = TestFrames.of(200, 80, 1);
                try {
                    paragraph.paint(target.frame(), 0, top, 200, ink);
                } finally {
                    target.end();
                }
                assertEquals(List.of(new Placement(paragraph.widthBetween(0, 2), top + ascent)), placements);
                var x = (int) (placements.getFirst().x() + width / 2);
                var y = (int) (top + ascent + descent - 2);
                assertEquals(ink, target.pixel(x, y));
            }
        }
    }
}
