package dev.goldberry.widgets.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.layout.Align;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Density;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.controls.badge.Badge;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.checkbox.Checkbox;
import dev.goldberry.widgets.controls.chip.Chip;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.radio.Radio;
import dev.goldberry.widgets.controls.radio.RadioGroup;
import dev.goldberry.widgets.controls.segmented.Segmented;
import dev.goldberry.widgets.controls.toggle.Toggle;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.nav.breadcrumbs.Breadcrumbs;
import dev.goldberry.widgets.nav.breadcrumbs.Crumb;
import dev.goldberry.widgets.panel.timeline.Entry;
import dev.goldberry.widgets.panel.timeline.Timeline;
import dev.goldberry.widgets.text.Text;

/// The text scale, end to end. Some controls keep a fixed height and others
/// accommodate a taller line when their base size runs out of room.
///
/// The unit half is `TextScaleTest`. This is the half that says the factor
/// reaches a laid-out frame at all — a scale applied to a `Typography` nothing
/// shapes with would pass every assertion there and draw the same picture.
class TextScaleLayoutTest {

    @BeforeEach
    void setUp() {
        RendererRequirement.enforce();
    }

    /// Every text box's laid-out size, at `scale`.
    private static List<float[]> textBoxes(Widget root, double scale) {
        var target = TestFrames.of(400, 300, 1.0f, 0);
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get()).textScale(scale);
        var tree = new ElementTree(root);
        var found = new ArrayList<float[]>();
        try (var render = RenderTree.create()) {
            render.update(target.frame(), renderer.render(tree));
            render.forEachPlacedBox(placed -> {
                if (placed.box().text() != null) {
                    found.add(new float[] {
                        placed.layout().width(), placed.layout().height()
                    });
                }
            });
        }
        return List.copyOf(found);
    }

    /// In a **row**, so the text box is the width of its content. In a `column`
    /// it would be stretched to the window and both scales would measure 400 —
    /// which is what the first version of this test asserted and why it says so
    /// here.
    @Test
    @DisplayName("a paragraph is shaped larger, so its box comes out wider and taller")
    void textGrows() {
        var root = new Row(new Text("Export the current selection"));

        var normal = textBoxes(root, 1.0).getFirst();
        var large = textBoxes(root, 1.5).getFirst();

        assertTrue(large[0] > normal[0] * 1.3, () -> "at 150% the text is " + large[0] + " wide against " + normal[0]);
    }

    /// The **height** is asserted through the font rather than through the box,
    /// and the reason is the same one that put the text in a row: a flex child is
    /// stretched on its cross axis, so a text box in a row is as tall as the row
    /// whatever its paragraph says. The width is the honest signal for a shaped
    /// paragraph; the line box is the honest signal for the type.
    @Test
    @DisplayName("and the line box grows with it, so lines do not overlap")
    void theLineBoxGrows() {
        var normal = TestFont.get()
                .of(new dev.goldberry.css.Typography("Inter", 13, dev.goldberry.assets.BundledFont.Weight.REGULAR, 18));
        var large = TestFont.get()
                .of(new dev.goldberry.css.Typography("Inter", 13, dev.goldberry.assets.BundledFont.Weight.REGULAR, 18)
                        .scaled(1.5));

        assertTrue(
                large.lineHeight() > normal.lineHeight() * 1.3,
                () -> "line height " + large.lineHeight() + " against " + normal.lineHeight());
    }

    @Test
    void enlargedCaptionsAndTrailFitTheirContainers() {
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get()).textScale(1.5);
        var trail = new Breadcrumbs(new Crumb("Home"), new Crumb("Reports"), new Crumb("May"));
        var timeline = new Timeline(new Entry("Start"), new Entry("End").withMarker(new Badge("IX")));
        var scene =
                new Column(new Row(new Badge("9")), trail, timeline, timeline.direction(Timeline.Direction.HORIZONTAL));
        try (var render = RenderTree.create()) {
            render.measure(renderer.render(new ElementTree(scene)), new DisplayScale(1), 480, Float.NaN);
            assertEquals(List.of(), render.overruns());
        }
    }

    @Test
    @DisplayName("and the default changes nothing at all, which is why no golden moved")
    void oneIsUnchanged() {
        var root = new Row(new Text("Export the current selection"));

        var implicitly = textBoxes(root, 1.0);
        var explicitly = new ArrayList<float[]>();
        var target = TestFrames.of(400, 300, 1.0f, 0);
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get());
        try (var render = RenderTree.create()) {
            render.update(target.frame(), renderer.render(new ElementTree(root)));
            render.forEachPlacedBox(placed -> {
                if (placed.box().text() != null) {
                    explicitly.add(new float[] {
                        placed.layout().width(), placed.layout().height()
                    });
                }
            });
        }

        assertEquals(implicitly.size(), explicitly.size());
        assertEquals(implicitly.getFirst()[0], explicitly.getFirst()[0], 1e-6);
        assertEquals(implicitly.getFirst()[1], explicitly.getFirst()[1], 1e-6);
    }

    @Test
    void aLongChoiceCanGrowWithoutCoveringTheNextControl() {
        var label = "Export selected application settings";
        var choices =
                new Column(new Toggle(label, true), new Checkbox(label, Checkbox.Value.CHECKED), new Radio("q", label));
        var inline = new RadioGroup("a", new Radio("a", "Enable updates"), new Radio("b", "Disable updates"))
                .styled("inline");
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK, Density.COMPACT), TestFont.get());
        try (var render = RenderTree.create()) {
            for (var scale : List.of(1.0, 1.5)) {
                renderer.textScale(scale);
                render.measure(renderer.render(new ElementTree(choices)), new DisplayScale(1), 160, Float.NaN);
                assertEquals(List.of(), render.overruns());
                render.forEachPlacedBox(placed -> {
                    var text = placed.box().text();
                    if (text != null) {
                        var bounds = placed.layout();
                        var layout = text.paragraph().layout(bounds.width(), text.flow());
                        assertTrue(layout.lineCount() > 1);
                        assertTrue(layout.height() <= bounds.height() + 1);
                    }
                });
                render.measure(renderer.render(new ElementTree(inline)), new DisplayScale(1), 240, Float.NaN);
                assertEquals(List.of(), render.overruns());
            }
        }
    }

    @Test
    void singleDigitsHaveEvenInkMargins() {
        var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK), TestFont.get());
        for (var digit : List.of("8", "9")) {
            var target = TestFrames.of(20, 20, 1, 0);
            try (var tree = RenderTree.create()) {
                tree.update(target.frame(), renderer.render(new ElementTree(new Badge(digit))));
                tree.forEachPlacedBox(placed -> {
                    if (placed.box().text() != null) {
                        BoxPainter.paintOne(target.frame(), placed.box(), placed.layout());
                    }
                });
            } finally {
                target.end();
            }
            var left = 20;
            var right = 20;
            for (int x = 0; x < 20; x++) {
                for (int y = 0; y < 20; y++) {
                    if (target.alphaAt(x, y) >= 128) {
                        left = Math.min(left, x);
                        right = Math.min(right, 19 - x);
                    }
                }
            }
            assertTrue(left < 10);
            assertEquals(left, right, 1, digit);
        }
    }

    @Test
    void centredControlsFollowTheSameLineAndGrowOnlyWhenNeeded() {
        var row = new Row(
                new Button("Åland"),
                new Toggle("Åland", true),
                new Checkbox("Åland", Checkbox.Value.CHECKED),
                new Radio("a", "Åland"),
                new Chip("Åland"),
                new Chip("Åland").styled("outlined"),
                new Chip("Åland", true, () -> {}),
                new Segmented("a", new Option("a", "Åland"), new Option("b", "Other")),
                new Badge("8"));
        try (var render = RenderTree.create()) {
            for (var density : Density.values()) {
                var renderer = new WidgetRenderer(Controls.stylesheets(Theme.NORD_DARK, density), TestFont.get());
                for (var scale : List.of(1.0, 1.5)) {
                    var box = renderer.textScale(scale)
                            .render(new ElementTree(row))
                            .alignItems(Align.CENTER);
                    var size = render.measure(box, new DisplayScale(1), 1024, Float.NaN);
                    assertEquals(List.of(), render.overruns());
                    var base = density == Density.REGULAR ? 32 : 28;
                    assertEquals(scale == 1 ? base : 34, size.height());
                    var heights = new ArrayList<Float>();
                    render.forEachPlacedBox(placed -> {
                        var bounds = placed.layout();
                        if (placed.box().text() != null) {
                            assertEquals(size.height() / 2, bounds.top() + bounds.height() / 2, 0.5);
                        }
                        if (placed.box().owner() instanceof Element element) {
                            if ("chip".equals(element.type())) {
                                heights.add(bounds.height());
                            } else if ("badge".equals(element.type())) {
                                assertEquals(scale == 1 ? 20 : 28, bounds.height());
                                assertEquals(bounds.height(), bounds.width());
                            }
                        }
                    });
                    var chipHeight = scale == 1 ? 24f : 34f;
                    assertEquals(List.of(chipHeight, chipHeight, chipHeight), heights);
                }
            }
        }
    }
}
