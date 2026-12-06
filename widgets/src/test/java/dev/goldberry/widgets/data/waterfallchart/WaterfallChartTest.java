package dev.goldberry.widgets.data.waterfallchart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.data.ChartStatus;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.view.ChartMessage;

class WaterfallChartTest {

    private static final Attributes ATTRIBUTES = Attributes.NONE.id("variance");
    private static final Series CHANGES = Series.of("Variance", 10, -15, 0, 9);
    private static final List<String> LABELS = List.of("Opening", "Costs", "", "Sales");

    @Test
    void accumulatesSignedChangesAndKeepsZeroAndTheTotal() {
        var data = WaterfallData.of(CHANGES.values(), LABELS);
        assertEquals(
                List.of(
                        new WaterfallData.Bar("Opening", 10, 0, 10, false),
                        new WaterfallData.Bar("Costs", -15, 10, -5, false),
                        new WaterfallData.Bar("3", 0, -5, -5, false),
                        new WaterfallData.Bar("Sales", 9, -5, 4, false),
                        new WaterfallData.Bar("Total", 4, 0, 4, true)),
                data.bars());
        assertEquals(-5, data.min());
        assertEquals(10, data.max());
        assertEquals("0.3", WaterfallData.number(0.1 + 0.2));

        var empty = new WaterfallChart(Series.of("Variance"));
        assertEquals(
                ChartStatus.NO_DATA,
                assertInstanceOf(ChartMessage.class, empty.children().getFirst())
                        .text());
    }

    @Test
    void rejectsUnknownChangesAndOverflowBeforePainting() {
        assertThrows(IllegalArgumentException.class, () -> new WaterfallChart(Series.of("Variance", Double.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WaterfallChart(Series.of("Variance", Double.NEGATIVE_INFINITY)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WaterfallChart(Series.of("Variance", Double.MAX_VALUE, Double.MAX_VALUE)));
    }

    @Test
    void inflatesOneNamedSeriesAndItsPointLabels() {
        var node = KdlParser.parse("""
                waterfall-chart id="variance" {
                    series name="Variance" {
                        point "Opening" 10
                        point "Costs" -15
                        point "" 0
                        point "Sales" 9
                    }
                }
                """).getFirst();
        var chart = assertInstanceOf(WaterfallChart.class, Widgets.inflater().inflate(node));
        assertEquals(ATTRIBUTES.id(), chart.id());
        assertEquals(CHANGES, chart.series());
        assertEquals(LABELS, chart.categories());
    }

    @Test
    void paintsFloatingBarsAndReadsTheSameChangeByPointerAndKeyboard() {
        RendererRequirement.enforce();
        var chart = new WaterfallChart(CHANGES, LABELS, ATTRIBUTES);
        try (var session = session(chart)) {
            var image = session.frame();
            var plot = session.byRole(Role.FIGURE, "Variance").orElseThrow();
            var surface = assertInstanceOf(WaterfallSurface.class, plot.widget());
            var geometry = surface.painted().geometry();
            assertNotNull(geometry);
            var bounds = session.regions().stream()
                    .filter(region -> region.owner() == plot)
                    .findFirst()
                    .orElseThrow()
                    .painted();
            var x = bounds.left() + geometry.xOf(1, surface.data().bars().size(), true);
            var y = bounds.top() + geometry.y().at(5 / surface.data().unit());
            assertEquals(0xFFCC0055, image.argb((int) x, (int) y), "the loss floats into positive values");

            var totalX = bounds.left() + geometry.xOf(4, surface.data().bars().size(), true);
            var totalY = bounds.top() + geometry.y().at(2 / surface.data().unit());
            assertEquals(0xFF1234CC, image.argb((int) totalX, (int) totalY), "the total is measured from zero");

            session.hover((float) x, (float) y);
            assertEquals("Variance: Costs -15, total -5", reading(session));

            session.router().focus(plot, true);
            session.key(Key.HOME).key(Key.RIGHT);
            assertEquals("Variance: Costs -15, total -5", reading(session));
            session.key(Key.RIGHT);
            assertEquals("Variance: 3 0, total -5", reading(session));
            session.key(Key.END);
            assertEquals("Variance: Total 4", reading(session));
            session.key(Key.ESCAPE);
            assertEquals("Variance", reading(session));
        }
    }

    @Test
    void rendersFiniteTotalsWhoseUnscaledSpanWouldOverflow() {
        RendererRequirement.enforce();
        var extremes = Series.of("Extreme", -Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE);
        try (var session = session(new WaterfallChart(extremes, List.of(), ATTRIBUTES))) {
            session.frame();
            var plot = session.byRole(Role.FIGURE, "Extreme").orElseThrow();
            var surface = assertInstanceOf(WaterfallSurface.class, plot.widget());
            var geometry = surface.painted().geometry();
            assertNotNull(geometry);
            var unit = surface.data().unit();
            var high = geometry.y().at(Double.MAX_VALUE / unit);
            var low = geometry.y().at(-Double.MAX_VALUE / unit);
            assertTrue(Double.isFinite(high) && Double.isFinite(low) && high < low);
        }
    }

    private static Session session(WaterfallChart chart) {
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, """
                #variance {
                  width: 420px;
                  height: 220px;
                  --gb-chart-1: #005500;
                  --gb-chart-2: #cc0055;
                  --gb-chart-3: #1234cc;
                }
                """));
        return Offscreen.of(420, 220).stylesheets(sheets).session(chart);
    }

    private static String reading(Session session) {
        return assertInstanceOf(
                        Semantics.class, session.byRole(Role.FIGURE).getFirst().widget())
                .accessibleName();
    }
}
