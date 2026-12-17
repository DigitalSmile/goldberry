package dev.goldberry.widgets.overlay.tooltip;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.golden.GoldenImage;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.root.TooltipPanel;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.core.Row;

/// What a `tooltip` actually looks like — the widget with no coverage at all
/// until it was looked at and found wanting.
///
/// A tooltip is drawn in a popup window of its own, so nothing about it appears
/// in any other image in this corpus: the launcher opens it, and a golden test
/// has no launcher. Rendered here as the panel it is, over a surface, which is
/// what it looks like on screen minus the window.
class TooltipGoldenTest {

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
    }

    private void paint(String name, Theme theme, int width, String text) {
        var scene = new Row(
                List.of(new TooltipPanel(text)), new dev.goldberry.widget.attr.Attributes("scene", Set.of(), "scene"));
        var renderer = new WidgetRenderer(
                List.of(Controls.baseStylesheet(), theme.load(), Stylesheet.parse(CascadeLayer.APPLICATION, """
                                #scene { padding: 12px; align-items: center;
                                         background: var(--gb-surface) }
                                """)),
                TestFont.get());

        GoldenImage.assertMatches(
                name,
                width,
                name.contains("wrapping") ? 96 : 48,
                1.0f,
                frame -> BoxPainter.paint(frame, renderer.render(new ElementTree(scene))));
    }

    @Test
    @DisplayName("a tooltip on the dark theme")
    void dark() {
        paint("tooltip-dark", Theme.NORD_DARK, 260, "Opens a platform popup window");
    }

    @Test
    @DisplayName("a tooltip on the light theme is the same plate")
    void light() {
        paint("tooltip-light", Theme.NORD_LIGHT, 260, "Opens a platform popup window");
    }

    @Test
    @DisplayName("a short one")
    void short_() {
        paint("tooltip-short", Theme.NORD_DARK, 120, "Save");
    }

    @ParameterizedTest
    @ValueSource(floats = {1, 1.25f, 1.5f})
    @DisplayName("a long identifier wraps inside the tooltip")
    void longIdentifier(float factor) {
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get());
        var box = renderer.render(new ElementTree(new TooltipPanel("abc123".repeat(20))));
        try (var render = RenderTree.create()) {
            var size = render.measure(box, new DisplayScale(factor), Float.NaN, Float.NaN);
            var edges = BoxEdges.content(box, size.width(), size.height());
            var text = box.text();
            var width = size.width() - edges.horizontal();
            var painted = text.paragraph().layout(width, text.flow());
            assertTrue(painted.width() <= width);
            assertTrue(painted.height() + edges.vertical() <= size.height());
        }
    }

    /// At 3× so the padding either side of the text can be counted rather than
    /// squinted at — a tooltip is 22 pixels tall, and "looks poor" is a claim
    /// about three of them.
    @Test
    @DisplayName("a tooltip, magnified")
    void magnified() {
        var scene = new Row(
                List.of(new TooltipPanel("Save the document")),
                new dev.goldberry.widget.attr.Attributes("scene", Set.of(), "scene"));
        var renderer = new WidgetRenderer(
                List.of(
                        Controls.baseStylesheet(),
                        Theme.NORD_DARK.load(),
                        Stylesheet.parse(CascadeLayer.APPLICATION, """
                                #scene { padding: 8px; align-items: center;
                                         background: var(--gb-surface) }
                                """)),
                TestFont.get());

        GoldenImage.assertMatches(
                "tooltip-magnified",
                540,
                120,
                3.0f,
                frame -> BoxPainter.paint(frame, renderer.render(new ElementTree(scene))));
    }

    /// A maximum width. Without one a tooltip is a
    /// single line as wide as its string, so a sentence of help text becomes a
    /// ribbon across the window that is harder to read than no tooltip at all.
    ///
    /// The picture is the assertion: the plate stops well inside a 600px frame
    /// and the sentence wraps, where before it would have run off the side.
    @Test
    @DisplayName("a tooltip long enough to need its maximum wraps inside it")
    void wrapsAtItsMaximum() {
        paint(
                "tooltip-wrapping",
                Theme.NORD_DARK,
                600,
                "Opens a platform popup window, which is the only kind that may"
                        + " leave the window it was opened from.");
    }
}
