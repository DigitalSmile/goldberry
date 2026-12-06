package dev.goldberry.widgets.data.bulletchart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.text.Text;

class BulletChartTest {

    @Test
    void markupBuildsTheWidgetWithDefaultsAndAttributes() {
        var node = KdlParser.parse("""
                bullet-chart "Uptime" id="uptime" class="kpi" actual=86 target=90 low=60 high=80
                """).getFirst();
        var chart = assertInstanceOf(BulletChart.class, Widgets.inflater().inflate(node));
        assertEquals(
                new BulletChart("Uptime", 86, 90, 0, 100, 60, 80).id("uptime").styled("kpi"), chart);
        assertEquals(Role.FIGURE, chart.role());
        assertEquals(
                "Uptime. Actual 86 · Target 90. Lower 0 to 60 · Middle 60 to 80 · Upper 80 to 100",
                chart.accessibleName());
        assertEquals(
                List.of("Uptime", "Actual 86 · Target 90", "Lower 0 to 60 · Middle 60 to 80 · Upper 80 to 100"),
                chart.children().stream()
                        .filter(Text.class::isInstance)
                        .map(Text.class::cast)
                        .map(Text::content)
                        .toList());
    }

    @Test
    void reportsNegativeZeroAsZero() {
        var chart = new BulletChart("Capacity", -0.0, 0, -10, 10, -5, 5);

        assertEquals(
                "Capacity. Actual 0 · Target 0. Lower -10 to -5 · Middle -5 to 5 · Upper 5 to 10",
                chart.accessibleName());
    }

    @Test
    void invalidMeasuresAndScalesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new BulletChart(" ", 86, 90, 0, 100, 60, 80));
        assertThrows(IllegalArgumentException.class, () -> new BulletChart("CPU", 86, 90, 0, 100, 80, 60));
        assertThrows(IllegalArgumentException.class, () -> new BulletChart("CPU", 86, 101, 0, 100, 60, 80));
        assertThrows(IllegalArgumentException.class, () -> new BulletChart("CPU", Double.NaN, 90, 0, 100, 60, 80));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BulletChart("CPU", 0, 0, -Double.MAX_VALUE, Double.MAX_VALUE, -1, 1));

        var malformed = KdlParser.parse("""
                bullet-chart "CPU" actual=86 target=90 min="zero" low=60 high=80
                """).getFirst();
        var missing =
                KdlParser.parse("bullet-chart \"CPU\" actual=86 low=60 high=80").getFirst();
        assertThrows(IllegalArgumentException.class, () -> Widgets.inflater().inflate(malformed));
        assertThrows(IllegalArgumentException.class, () -> Widgets.inflater().inflate(missing));
    }

    @Test
    void thePlotUsesItsFixedScaleAndTheFigureStaysOutOfTabTraversal() {
        RendererRequirement.enforce();
        var chart = new BulletChart("Capacity", 0, 10, -10, 10, -5, 5);
        var sheet = Stylesheet.parse(CascadeLayer.APPLICATION, """
                bullet-chart-plot {
                    width: 200px;
                    height: 24px;
                    --gb-bullet-low: #112233;
                    --gb-bullet-middle: #334455;
                    --gb-bullet-high: #556677;
                    --gb-bullet-actual: #880000;
                    --gb-bullet-target: #007700;
                }
                """);
        var next = new Button("Next", () -> {});

        try (var session = Offscreen.of(320, 220).stylesheets(List.of(sheet)).session(new Column(chart, next))) {
            assertTrue(session.byRole(Role.FIGURE, chart.accessibleName()).isPresent());
            session.key(Key.TAB);
            assertSame(
                    session.byRole(Role.BUTTON, "Next").orElseThrow(),
                    session.focused().orElseThrow());

            var image = session.frame();
            var plot = session.regions().stream()
                    .filter(region -> region.owner() instanceof Element element
                            && element.widget() instanceof Styled styled
                            && styled.cssType().equals("bullet-chart-plot"))
                    .findFirst()
                    .orElseThrow()
                    .painted();
            int left = (int) plot.left();
            int top = (int) plot.top();
            int middle = top + 12;
            assertEquals(0xFF112233, image.argb(left + 25, top + 3));
            assertEquals(0xFF334455, image.argb(left + 100, top + 3));
            assertEquals(0xFF556677, image.argb(left + 175, top + 3));
            assertEquals(0xFF880000, image.argb(left + 95, middle));
            assertEquals(0xFF334455, image.argb(left + 105, middle));
            assertEquals(0xFF007700, image.argb((int) plot.right() - 1, middle));
        }
    }
}
