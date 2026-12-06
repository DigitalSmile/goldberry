package dev.goldberry.plot.scatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.image.Image;
import dev.goldberry.input.PointerRouter;
import dev.goldberry.input.event.PointerEvent.PinchPhase;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Mod;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;

class ScatterPlotTest {

    private static final ScatterPoint MIDDLE = new ScatterPoint(0, 1.5);
    private static final ScatterPoint RIGHT = new ScatterPoint(6, -2);
    private static final ScatterPoint LEFT = new ScatterPoint(-2, 12);
    private static final List<ScatterPoint> POINTS = List.of(MIDDLE, RIGHT, LEFT);
    private static final Attributes ATTRIBUTES =
            Attributes.NONE.id("measurements").name("Measurements");
    private static final int MARKER = 0xFFE500C8;

    @Test
    void ownsAnImmutablePointSnapshot() {
        var source = new ArrayList<>(POINTS);
        var plot = new ScatterPlot(source);
        source.clear();

        assertEquals(POINTS, plot.points());
        assertThrows(UnsupportedOperationException.class, () -> plot.points().add(MIDDLE));
    }

    @Test
    void requiresTwoFiniteCoordinates() {
        for (var invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new ScatterPoint(invalid, 0));
            assertThrows(IllegalArgumentException.class, () -> new ScatterPoint(0, invalid));
        }
    }

    @Test
    void inflatesNumericPointsAndAxisLabelsThroughTheWidgetCatalogue() {
        var node = KdlParser.parse("""
                scatter-plot id="measurements" x-label="Wavelength (nm)" y-label="Signal (mV)" {
                    scatter-point 0 1.5
                    scatter-point 6 -2
                    scatter-point -2 12
                }
                """).getFirst();
        var plot = assertInstanceOf(ScatterPlot.class, Widgets.inflater().inflate(node));

        assertEquals(POINTS, plot.points());
        assertEquals("Wavelength (nm)", plot.xLabel());
        assertEquals("Signal (mV)", plot.yLabel());
        assertEquals("measurements", plot.attributes().id());
    }

    @Test
    void refusesMalformedCoordinatesAndDashboardPointChildren() {
        var nodes = KdlParser.parse("""
                scatter-plot {
                    scatter-point 1
                }
                scatter-plot {
                    scatter-point 1 "two"
                }
                scatter-plot {
                    point "label" 2
                }
                """);
        var inflater = Widgets.inflater();
        for (var node : nodes) {
            assertThrows(IllegalArgumentException.class, () -> inflater.inflate(node));
        }
    }

    @Test
    void resetsTheReadingWhenPointsChangeOnTheSameMountedPlot() {
        var plot = new ScatterPlot(POINTS).withAttributes(ATTRIBUTES);
        var tree = new ElementTree(plot);
        try {
            var figure = tree.root().children().getFirst();
            var router = new PointerRouter();
            router.focusRoot(tree.root());
            router.focus(figure, true);
            router.keyPressed(Key.END, Modifiers.NONE, false);
            tree.flush();
            assertEquals("Measurements: X -2, Y 12", reading(figure));

            tree.update(plot.withAxisLabels("Input", "Output"));
            tree.flush();
            assertEquals("Measurements: Input -2, Output 12", reading(figure));

            tree.update(new ScatterPlot(List.of(MIDDLE)).withAttributes(ATTRIBUTES));
            tree.flush();
            assertEquals("Measurements", reading(figure));
            router.keyPressed(Key.RIGHT, Modifiers.NONE, false);
            tree.flush();
            assertEquals("Measurements: X 0, Y 1.5", reading(figure));
        } finally {
            tree.unmount();
        }
    }

    @Test
    @Timeout(20)
    void paintsNumericSpacingAndReadsPointsByPointerAndKeyboard() {
        RendererRequirement.enforce();
        var plot = new ScatterPlot(POINTS)
                .withAxisLabels("Wavelength (nm)", "Signal (mV)")
                .withAttributes(ATTRIBUTES);

        try (var session = session(plot)) {
            var markers = markers(session.frame());
            assertEquals(3, markers.size());
            var left = markers.getFirst();
            var middle = markers.get(1);
            var right = markers.getLast();
            assertEquals(0.25, (middle.x() - left.x()) / (right.x() - left.x()), 0.02);
            assertEquals(0.75, (middle.y() - left.y()) / (right.y() - left.y()), 0.02);
            assertTrue(left.y() < right.y());

            session.key(Key.TAB);
            assertEquals("Measurements", reading(session));
            session.key(Key.RIGHT);
            assertEquals("Measurements: Wavelength (nm) 0, Signal (mV) 1.5", reading(session));
            session.key(Key.RIGHT);
            assertEquals("Measurements: Wavelength (nm) 6, Signal (mV) -2", reading(session));
            session.key(Key.END);
            assertEquals("Measurements: Wavelength (nm) -2, Signal (mV) 12", reading(session));
            session.key(Key.LEFT);
            assertEquals("Measurements: Wavelength (nm) 6, Signal (mV) -2", reading(session));
            session.key(Key.HOME);
            assertEquals("Measurements: Wavelength (nm) 0, Signal (mV) 1.5", reading(session));
            session.key(Key.ESCAPE);
            assertEquals("Measurements", reading(session));

            session.hover(middle.x() + 4, middle.y());
            assertEquals("Measurements: Wavelength (nm) 0, Signal (mV) 1.5", reading(session));
            session.hover(middle.x() + 12, middle.y());
            assertEquals("Measurements", reading(session));
        }
    }

    @Test
    @Timeout(20)
    void paintsBothExtremesAcrossAnOverflowingSpanAndAdjacentValues() {
        RendererRequirement.enforce();
        var plot = new ScatterPlot(List.of(
                        new ScatterPoint(-Double.MAX_VALUE, Math.nextDown(Double.MAX_VALUE)),
                        new ScatterPoint(Double.MAX_VALUE, Double.MAX_VALUE)))
                .withAttributes(ATTRIBUTES);

        try (var session = session(plot)) {
            var markers = markers(session.frame());
            assertEquals(2, markers.size());
            assertTrue(markers.getLast().y() < markers.getFirst().y());
        }
    }

    @Test
    @Timeout(20)
    void zoomsAtThePointerAndPansAnAlreadyZoomedPlot() {
        RendererRequirement.enforce();
        var clicks = new AtomicInteger();
        var plot = navigationPlot().withAttributes(ATTRIBUTES.onClick(_ -> clicks.incrementAndGet()));
        try (var session = session(plot)) {
            var before = markers(session.frame());
            var anchor = before.get(1);
            assertFalse(session.router().pointerWheel(anchor.x(), anchor.y(), 0, -1));
            assertEquals(3, markers(session.frame()).size());

            assertTrue(session.router().pointerWheel(anchor.x(), anchor.y(), 0, -1, Modifiers.of(Mod.CTRL)));
            var zoomed = markers(session.frame());
            assertEquals(1, zoomed.size());
            assertEquals(anchor.x(), zoomed.getFirst().x(), 1);
            assertEquals(anchor.y(), zoomed.getFirst().y(), 1);

            session.drag(anchor.x(), anchor.y(), anchor.x() + 12, anchor.y() + 6);
            assertEquals(0, clicks.get());
            var moved = markers(session.frame()).getFirst();
            assertEquals(anchor.x() + 12, moved.x(), 1);
            assertEquals(anchor.y() + 6, moved.y(), 1);

            session.key(Key.DIGIT_0);
            assertEquals(before, markers(session.frame()));
            session.click(anchor.x(), anchor.y());
            assertEquals(1, clicks.get());
        }
    }

    @Test
    @Timeout(20)
    void supportsTrackpadPinchAndKeyboardNavigation() {
        RendererRequirement.enforce();
        try (var session = session(navigationPlot())) {
            var initial = markers(session.frame());
            var anchor = initial.get(1);
            session.hover(anchor.x(), anchor.y());
            assertTrue(session.router().pointerPinch(PinchPhase.CHANGED, 1.25f, Modifiers.NONE));
            assertEquals(1, markers(session.frame()).size());

            session.key(Key.TAB).key(Key.DIGIT_0).key(Key.PLUS);
            var zoomed = markers(session.frame()).getFirst();
            session.key(Key.RIGHT, Modifiers.of(Mod.SHIFT));
            assertTrue(markers(session.frame()).getFirst().x() < zoomed.x());
            session.key(Key.MINUS);
            assertEquals(initial, markers(session.frame()));
        }
    }

    private static ScatterPlot navigationPlot() {
        return new ScatterPlot(List.of(new ScatterPoint(0, 0), new ScatterPoint(30, 60), new ScatterPoint(100, 100)))
                .withAttributes(ATTRIBUTES);
    }

    @Test
    @Timeout(20)
    void showsPreciseAxisLabelsAtMaximumZoom() {
        RendererRequirement.enforce();
        var plot =
                new ScatterPlot(List.of(new ScatterPoint(0, 0), new ScatterPoint(100, 10))).withAttributes(ATTRIBUTES);
        try (var session = session(plot)) {
            session.frame();
            assertTrue(session.router().pointerWheel(200, 113, 0, -24, Modifiers.of(Mod.CTRL)));
            var frame = session.frame();
            assertTrue(IntStream.range(40, 190)
                    .anyMatch(y -> IntStream.range(0, 12).anyMatch(x -> {
                        var pixel = frame.argb(x, y);
                        var red = (pixel >>> 16) & 0xff;
                        var green = (pixel >>> 8) & 0xff;
                        var blue = pixel & 0xff;
                        return red > 128 && red > 2 * Math.max(green, blue);
                    })));
        }
    }

    @Test
    @Timeout(20)
    void namesAnEmptyPlotAndSkipsItInTabTraversal() {
        RendererRequirement.enforce();
        try (var session = session(new ScatterPlot(List.of()).withAttributes(ATTRIBUTES))) {
            assertEquals("Measurements: No data", reading(session));
            session.key(Key.TAB);
            assertNull(session.router().focused());
        }
    }

    private static List<LogicalPoint> markers(Image image) {
        // The samples have disjoint x projections. Average each run of coloured columns.
        var centers = new ArrayList<LogicalPoint>();
        var count = 0;
        var sumX = 0;
        var sumY = 0;
        for (var x = 0; x < image.width(); x++) {
            var previousCount = count;
            for (var y = 0; y < image.height(); y++) {
                if (image.argb(x, y) == MARKER) {
                    count++;
                    sumX += x;
                    sumY += y;
                }
            }
            if (count > 0 && count == previousCount) {
                centers.add(new LogicalPoint((float) sumX / count + 0.5f, (float) sumY / count + 0.5f));
                count = 0;
                sumX = 0;
                sumY = 0;
            }
        }
        return centers;
    }

    private static Session session(ScatterPlot plot) {
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.add(PlotStyles.stylesheet());
        sheets.add(Stylesheet.parse(CascadeLayer.APPLICATION, """
                #measurements {
                  width: 420px;
                  height: 240px;
                  color: #ff0000;
                  --gb-chart-1: #e500c8;
                }
                """));
        return Offscreen.of(420, 240).stylesheets(sheets).session(plot);
    }

    private static String reading(Session session) {
        return reading(session.byRole(Role.FIGURE).getFirst());
    }

    private static String reading(Element figure) {
        return assertInstanceOf(Semantics.class, figure.widget()).accessibleName();
    }
}
