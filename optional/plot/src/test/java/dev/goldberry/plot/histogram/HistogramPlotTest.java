package dev.goldberry.plot.histogram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.kdl.KdlSyntaxException;
import dev.goldberry.plot.view.Mark;
import dev.goldberry.plot.view.Sample;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widgets.Widgets;

class HistogramPlotTest {

    @Test
    void countsEdgeValuesOnceAndIncludesTheRightmostEndpoint() {
        var values = List.of(0.0, 0.0, 1.0, 1.999, 2.0, 3.0, 4.0);
        assertEquals(
                List.of(
                        new HistogramBins(0, 1, 2), new HistogramBins(1, 2, 2),
                        new HistogramBins(2, 3, 1), new HistogramBins(3, 4, 2)),
                HistogramBins.count(values, 4));
        assertEquals(
                List.of(new HistogramBins(-1, 0, 1), new HistogramBins(0, 1, 3)),
                HistogramBins.count(List.of(-1.0, -0.0, 0.0, 1.0), 2));
    }

    @Test
    void handlesConstantDataAdjacentValuesAndASpanLargerThanADouble() {
        assertEquals(List.of(), HistogramBins.count(List.of(), 10));
        assertEquals(List.of(new HistogramBins(4.5, 5.5, 3)), HistogramBins.count(List.of(5.0, 5.0, 5.0), 10));
        var adjacent = Math.nextUp(1.0);
        assertEquals(List.of(new HistogramBins(1, adjacent, 2)), HistogramBins.count(List.of(1.0, adjacent), 256));
        var max = Double.MAX_VALUE;
        assertEquals(
                List.of(new HistogramBins(-max, 0, 1), new HistogramBins(0, max, 2)),
                HistogramBins.count(List.of(-max, 0.0, max), 2));
        assertEquals(
                List.of(new HistogramBins(Math.nextDown(max), max, 2)), HistogramBins.count(List.of(max, max), 10));
    }

    @Test
    void usesTheBinIntervalsForBarsAndKeepsEmptyBinsReadable() {
        var plot = new HistogramPlot(List.of(0.0, 0.0, 3.0), 3);
        var data = plot.view().data();

        assertEquals(List.of(new Mark.Bar(0, 0, 1, 2), new Mark.Bar(2, 0, 3, 1)), data.marks());
        assertEquals(
                List.of("[0, 1): 2", "[1, 2): 0", "[2, 3]: 1"),
                data.samples().stream().map(Sample::reading).toList());
        assertEquals(
                List.of(true, true, false),
                data.samples().stream().map(Sample::openRight).toList());
    }

    @Test
    void separatesAdjacentBarsWithEqualFrequencies() {
        var plot = new HistogramPlot(List.of(0.0, 0.5, 1.0, 1.5, 2.0, 3.0), 3);

        assertEquals(
                List.of(
                        new Mark.Bar(0, 0, 1, 2),
                        new Mark.Bar(1, 0, 2, 2),
                        new Mark.Line(1, 0, 1, 2),
                        new Mark.Bar(2, 0, 3, 2),
                        new Mark.Line(2, 0, 2, 2)),
                plot.view().data().marks());
    }

    @Test
    void clearsTheReadingWhenChangedMeasurementsProduceTheSameBins() {
        var attributes = Attributes.NONE.name("Distribution");
        var original = new HistogramPlot(List.of(0.0, 0.2, 2.0), 2).withAttributes(attributes);
        var changed = new HistogramPlot(List.of(0.0, 0.7, 2.0), 2).withAttributes(attributes);
        assertEquals(original.view().data(), changed.view().data());

        var tree = new ElementTree(original);
        try {
            var figure = tree.root().children().getFirst();
            assertInstanceOf(Handles.class, figure.widget())
                    .onKey(new KeyEvent(KeyEvent.Kind.PRESSED, Key.HOME, Modifiers.NONE, false, figure));
            tree.flush();
            assertEquals(
                    "Distribution: [0, 1): 2",
                    assertInstanceOf(Semantics.class, figure.widget()).accessibleName());

            tree.update(changed);
            tree.flush();
            assertEquals(
                    "Distribution",
                    assertInstanceOf(Semantics.class, figure.widget()).accessibleName());
        } finally {
            tree.unmount();
        }
    }

    @Test
    void snapshotsDataAndRejectsNonFiniteValuesOrInvalidBinCounts() {
        var data = new ArrayList<>(List.of(1.0, 2.0));
        var plot = new HistogramPlot(data);
        data.clear();

        assertEquals(List.of(1.0, 2.0), plot.values());
        assertEquals(10, plot.bins());
        assertThrows(IllegalArgumentException.class, () -> new HistogramPlot(List.of(Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> new HistogramPlot(List.of(Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class, () -> new HistogramPlot(List.of(1.0), 0));
        assertThrows(IllegalArgumentException.class, () -> new HistogramPlot(List.of(1.0), 257));
    }

    @Test
    void inflatesMeasurementsAndAnExplicitBinCount() {
        var node = KdlParser.parse("""
                histogram-plot 1 4 5 5 8 bins=4 x-label="Value (mV)" y-label="Observations" id="signals"
                """).getFirst();
        var plot = assertInstanceOf(HistogramPlot.class, Widgets.inflater().inflate(node));

        assertEquals(List.of(1.0, 4.0, 5.0, 5.0, 8.0), plot.values());
        assertEquals(4, plot.bins());
        assertEquals("Value (mV)", plot.xLabel());
        assertEquals("Observations", plot.yLabel());
        assertEquals("signals", plot.attributes().id());
    }

    @Test
    void markupRejectsNonNumericValuesAndFractionalBinCounts() {
        var inflater = Widgets.inflater();
        var nodes = KdlParser.parse("""
                histogram-plot 1 "two" bins=4
                histogram-plot 1 2 bins="four"
                histogram-plot 1 2 bins=4.5
                """);

        assertThrows(IllegalArgumentException.class, () -> inflater.inflate(nodes.getFirst()));
        assertThrows(IllegalArgumentException.class, () -> inflater.inflate(nodes.get(1)));
        assertThrows(KdlSyntaxException.class, () -> inflater.inflate(nodes.getLast()));
    }
}
