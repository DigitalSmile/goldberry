package dev.goldberry.widgets.form.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.paint.BoxPainter.Placed;
import dev.goldberry.paint.TestFrames;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.WidgetRenderer;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Density;
import dev.goldberry.widgets.controls.TestFont;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.select.Select;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.form.datepicker.DatePicker;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.form.timepicker.TimePicker;

class FieldGeometryTest {

    private static final String SAMPLE = "Agjp ÅÉgjpqy Йёж";

    @BeforeEach
    void requireRenderer() {
        RendererRequirement.enforce();
    }

    @Test
    void captionFollowsTheFirstValueBaselineEvenWithAMessage() {
        var fields = new Column(
                row(new TextInput(SAMPLE, null)),
                row(new Select("one", _ -> {}, new Option("one", "One"))),
                row(new DatePicker(YearMonth.of(2026, 12)).value("2026-12-15")),
                row(new TimePicker().value("12:34")));
        for (var theme : Theme.values()) {
            for (var density : Density.values()) {
                for (var scale : List.of(1.0, 1.25, 1.5)) {
                    checkLayout(fields, theme, density, scale, 1);
                }
                checkLayout(fields, theme, density, 1.5, 1.25f);
            }
        }
    }

    private static FieldBox row(Widget control) {
        return new FieldBox("Label", List.of(control), false, "Help", Attributes.NONE.classes("horizontal"), () -> {});
    }

    private static void checkLayout(Widget fields, Theme theme, Density density, double scale, float display) {
        var renderer = new WidgetRenderer(Controls.stylesheets(theme, density), TestFont.get()).textScale(scale);
        var target = TestFrames.of(600, 400, display, 0);
        try (var render = RenderTree.create()) {
            render.update(target.frame(), renderer.render(new ElementTree(fields)));
            var labels = new ArrayList<Double>();
            var values = new ArrayList<Double>();
            render.forEachPlacedBox(placed -> {
                if (placed.box().owner() instanceof Element element) {
                    switch (element.type()) {
                        case "field-label" -> labels.add(baseline(placed));
                        case "text-value", "select-value" -> values.add(baseline(placed));
                        case "text-input", "select" -> {
                            if (scale == 1) {
                                assertEquals(
                                        density == Density.COMPACT ? 28 : 32,
                                        placed.layout().height());
                            } else if (scale == 1.5) {
                                assertTrue(placed.layout().height() > 32);
                            }
                        }
                        default -> {}
                    }
                }
            });
            assertEquals(4, labels.size());
            assertEquals(4, values.size());
            for (int i = 0; i < labels.size(); i++) {
                assertEquals(values.get(i), labels.get(i), 1, theme + " " + density + " " + scale + " row " + i);
            }
        } finally {
            target.end();
        }
    }

    private static double baseline(Placed placed) {
        var box = placed.box();
        var area = placed.layout();
        return area.top()
                + BoxEdges.content(box, area.width(), area.height()).top()
                + box.text().paragraph().font().ascent();
    }

    @Test
    void enlargedInputPreservesTheInkOfATallReference() {
        for (var theme : Theme.values()) {
            for (var density : Density.values()) {
                for (var display : List.of(1, 2)) {
                    var reference = ink(theme, density, display, "height: 48px");
                    assertTrue(reference > 0);
                    assertEquals(reference, ink(theme, density, display, ""), theme + " " + density + " " + display);
                }
            }
        }
    }

    private static int ink(Theme theme, Density density, int display, String height) {
        var sheets = new ArrayList<>(Controls.stylesheets(theme, density));
        sheets.add(Stylesheet.parse(
                CascadeLayer.APPLICATION,
                "text-input { background: none; border-color: transparent; " + height + " }"));
        var renderer = new WidgetRenderer(sheets, TestFont.get()).textScale(1.5);
        var target = TestFrames.of(400 * display, 60 * display, display, 0);
        try (var render = RenderTree.create()) {
            render.update(target.frame(), renderer.render(new ElementTree(new Column(new TextInput(SAMPLE, null)))));
            render.paint(target.frame());
        } finally {
            target.end();
        }
        int covered = 0;
        for (int y = 0; y < 60 * display; y++) {
            for (int x = 0; x < 400 * display; x++) {
                if (target.alphaAt(x, y) >= 128) {
                    covered++;
                }
            }
        }
        return covered;
    }
}
