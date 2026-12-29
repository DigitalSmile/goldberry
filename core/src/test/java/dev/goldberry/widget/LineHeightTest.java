package dev.goldberry.widget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Typography;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.font.Fonts;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;

class LineHeightTest {

    @BeforeEach
    void requireRenderer() {
        RendererRequirement.enforce();
    }

    private record Label(String kind) implements Widget.Leaf, Styled, Paints {
        @Override
        public Set<String> classes() {
            return Set.of(kind);
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.text(context.paragraph(style, "HH\nHH"), style.color()).style(style);
        }
    }

    @Test
    void lineMetricsShareAFaceAndSplitTheLeading() {
        try (var fonts = Fonts.bundled()) {
            var type = Typography.INITIAL;
            var natural = fonts.of(type);
            for (int height : List.of(14, 20, 48)) {
                var styled = fonts.forLine(type.lineHeight(height));
                assertSame(natural.face(), styled.face());
                assertSame(styled, fonts.forLine(type.lineHeight(height)));
                assertEquals(natural.lineHeight(), styled.naturalLineHeight());
                assertEquals(height, styled.lineHeight());
                assertEquals((height - natural.lineHeight()) / 2, styled.ascent() - natural.ascent(), 1e-6);
            }
        }
    }

    @Test
    void changingOnlyFontSizeKeepsTheDefaultLineProportional() {
        try (var fonts = Fonts.bundled()) {
            var sheet = Stylesheet.parse(CascadeLayer.APPLICATION, ".large { font-size: 40px }");
            var renderer = new WidgetRenderer(List.of(sheet), fonts);
            var text = renderer.render(new ElementTree(new Label("large"))).text();
            var font = text.paragraph().font();
            assertEquals(40.0 * 20 / 15, font.lineHeight(), 0.001);
            assertTrue(font.lineHeight() >= font.naturalLineHeight());
        }
    }

    @Test
    void measureAndPaintShareTheScaledBaselineDistance() {
        try (var fonts = Fonts.bundled()) {
            var renderer = new WidgetRenderer(List.of(Stylesheet.parse(CascadeLayer.APPLICATION, """
                    .short { font-size: 15px; line-height: 20px }
                    .tall { font-size: 15px; line-height: 48px }
                    .ratio { font-size: 15px; line-height: 2 }
                    """)), fonts);
            var shortLine =
                    renderer.render(new ElementTree(new Label("short"))).text().paragraph();
            var tall = renderer.render(new ElementTree(new Label("tall")));
            var paragraph = tall.text().paragraph();
            assertNotSame(shortLine, paragraph);
            assertEquals(40, shortLine.layout(Paragraph.UNCONSTRAINED).height());
            assertEquals(96, paragraph.layout(Paragraph.UNCONSTRAINED).height());
            assertEquals(14, paragraph.font().ascent() - shortLine.font().ascent(), 1e-6);
            var target = TestFrames.of(100, 96, 1, 0);
            try {
                BoxPainter.paint(target.frame(), tall);
            } finally {
                target.end();
            }
            int painted = 0;
            for (int y = 0; y < 48; y++) {
                for (int x = 0; x < 100; x++) {
                    int ink = target.alphaAt(x, y);
                    assertEquals(ink, target.alphaAt(x, y + 48));
                    if (ink > 0) painted++;
                }
            }
            assertTrue(painted > 0);
            renderer.textScale(1.5);
            assertEquals(
                    72,
                    renderer.render(new ElementTree(new Label("tall")))
                            .text()
                            .paragraph()
                            .font()
                            .lineHeight());
            assertEquals(
                    45,
                    renderer.render(new ElementTree(new Label("ratio")))
                            .text()
                            .paragraph()
                            .font()
                            .lineHeight());
        }
    }
}
