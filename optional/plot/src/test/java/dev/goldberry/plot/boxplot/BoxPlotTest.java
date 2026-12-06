package dev.goldberry.plot.boxplot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.kdl.KdlParser;
import dev.goldberry.plot.view.Mark;
import dev.goldberry.plot.view.Sample;
import dev.goldberry.widgets.Widgets;

class BoxPlotTest {

    @Test
    void excludesTheOddMedianAndDrawsWhiskersToObservedValuesInsideTheFences() {
        var sample = BoxSeries.of("Measure", 100, 8, 2, 4, 0, 6, 10, 12, -50);
        assertEquals(new BoxSummary(0, 1, 6, 11, 12, List.of(-50.0, 100.0)), BoxSummary.of(sample.values()));
        assertEquals(100.0, sample.values().getFirst());
    }

    @Test
    void includesFenceValuesAndSupportsASingleObservation() {
        var atFences = BoxSeries.of("Fences", 0, 3, 3, 3, 4, 5, 5, 5, 8);
        assertEquals(new BoxSummary(0, 3, 4, 5, 8, List.of()), BoxSummary.of(atFences.values()));
        assertEquals(new BoxSummary(7, 7, 7, 7, 7, List.of()), BoxSummary.of(List.of(7.0)));
    }

    @Test
    void computesFiniteMediansAndKeepsAnOutlierWhenTheFenceProductWouldOverflow() {
        var max = Double.MAX_VALUE;
        assertEquals(new BoxSummary(-max, -max, 0, max, max, List.of()), BoxSummary.of(List.of(-max, -max, max, max)));
        var low = -1.5e308;
        var high = -0.2e308;
        var sample = List.of(low, low, low, low, high, high, high, high, max);
        assertEquals(new BoxSummary(low, low, high, high, high, List.of(max)), BoxSummary.of(sample));
    }

    @Test
    void preparesNamedBoxesAndOutlierReadingsInGroupOrder() {
        var plot = new BoxPlot(
                List.of(BoxSeries.of("Control", 2, 3, 4, 5, 6, 7, 28), BoxSeries.of("Trial", 4, 6, 7, 8, 10)));
        var view = plot.view();
        var data = view.data();

        assertEquals(List.of("Control", "Trial"), view.xLabels());
        assertEquals(new Mark.Bar(0.7, 3, 1.3, 7), data.marks().getFirst());
        assertTrue(data.marks().contains(new Mark.Line(0.7, 5, 1.3, 5)));
        assertTrue(data.marks().contains(new Mark.Dot(1, 28)));
        assertEquals(
                List.of(
                        "Control, median 5, Q1 3, Q3 7, whiskers 2 to 7, outliers 1",
                        "Control, outlier 28",
                        "Trial, median 7, Q1 5, Q3 9, whiskers 4 to 10, outliers 0"),
                data.samples().stream().map(Sample::reading).toList());
    }

    @Test
    void snapshotsGroupsAndMeasurementsAndRejectsIncompleteSamples() {
        var values = new ArrayList<>(List.of(1.0, 2.0));
        var sample = new BoxSeries("Sample", values);
        var groups = new ArrayList<>(List.of(sample));
        var plot = new BoxPlot(groups);
        values.clear();
        groups.clear();

        assertEquals(List.of(sample), plot.series());
        assertEquals(List.of(1.0, 2.0), sample.values());
        assertThrows(IllegalArgumentException.class, () -> BoxSeries.of(" "));
        assertThrows(IllegalArgumentException.class, () -> BoxSeries.of("Empty"));
        assertThrows(IllegalArgumentException.class, () -> BoxSeries.of("Invalid", Double.NEGATIVE_INFINITY));
    }

    @Test
    void inflatesNamedMeasurementGroupsAndAxisLabels() {
        var node = KdlParser.parse("""
                box-plot id="samples" x-label="Experiment" y-label="Score" {
                    box-series "Control" 2 3 4 5 6 7 28
                    box-series "Trial" 4 6 7 8 10
                }
                """).getFirst();
        var plot = assertInstanceOf(BoxPlot.class, Widgets.inflater().inflate(node));

        assertEquals(
                List.of(BoxSeries.of("Control", 2, 3, 4, 5, 6, 7, 28), BoxSeries.of("Trial", 4, 6, 7, 8, 10)),
                plot.series());
        assertEquals("Experiment", plot.xLabel());
        assertEquals("Score", plot.yLabel());
        assertEquals("samples", plot.attributes().id());
    }

    @Test
    void markupRequiresAGroupNameAndNumericMeasurements() {
        var nodes = KdlParser.parse("""
                box-plot {
                    box-series 1 2
                }
                box-plot {
                    box-series "Group" "value"
                }
                box-plot {
                    box-series "Empty"
                }
                """);
        var inflater = Widgets.inflater();
        for (var node : nodes) {
            assertThrows(IllegalArgumentException.class, () -> inflater.inflate(node));
        }
    }
}
