package dev.goldberry.plot.heatmap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.kdl.KdlParser;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.view.Mark.Cell;
import dev.goldberry.plot.view.PlotView.ColorScale;
import dev.goldberry.plot.view.Sample;
import dev.goldberry.widgets.Widgets;

class HeatmapPlotTest {

    @Test
    void mapsGridCentresToCellsAndKeepsTheOriginalValueInTheReading() {
        var grid = new NumericGrid(10, -3, 4, 2, List.of(List.of(-8.0, 4.0), List.of(0.0, 8.0)));
        var view = new HeatmapPlot(grid).view();
        var data = view.data();

        assertEquals(
                List.of(
                        new Cell(8, -4, 12, -2, 0),
                        new Cell(12, -4, 16, -2, .75),
                        new Cell(8, -2, 12, 0, .5),
                        new Cell(12, -2, 16, 0, 1)),
                data.marks());
        assertEquals(
                List.of(
                        Sample.region(8, -4, 12, -2, "Value -8, X 10, Y -3", "Value -8"),
                        Sample.region(12, -4, 16, -2, "Value 4, X 14, Y -3", "Value 4"),
                        Sample.region(8, -2, 12, 0, "Value 0, X 10, Y -1", "Value 0"),
                        Sample.region(12, -2, 16, 0, "Value 8, X 14, Y -1", "Value 8")),
                data.samples());
        assertEquals(8, data.minX());
        assertEquals(16, data.maxX());
        assertEquals(-4, data.minY());
        assertEquals(0, data.maxY());
        assertEquals(new ColorScale(-8, 8), view.colorScale());
    }

    @Test
    void mapsFlatValuesAndAnOverflowingValueRange() {
        var zeros = new NumericGrid(0, 0, 1, 1, List.of(List.of(-0.0, 0.0)));
        var view = new HeatmapPlot(zeros).view();
        assertTrue(view.colorScale().constant());
        for (var mark : view.data().marks()) {
            assertEquals(0.5, ((Cell) mark).intensity());
        }
        var flat = new NumericGrid(0, 0, 1, 1, List.of(List.of(2.0)));
        assertEquals(
                new Cell(-.5, -.5, .5, .5, .5),
                new HeatmapPlot(flat).view().data().marks().getFirst());
        var wide = new NumericGrid(0, 0, 1, 1, List.of(List.of(-Double.MAX_VALUE, 0.0, Double.MAX_VALUE)));
        var colors = new HeatmapPlot(wide)
                .view().data().marks().stream()
                        .map(Cell.class::cast)
                        .map(Cell::intensity)
                        .toList();
        assertEquals(List.of(0.0, .5, 1.0), colors);
    }

    @Test
    void inflatesRowsAndRejectsMalformedBoundsOrChildren() {
        var nodes = KdlParser.parse("""
                heatmap-plot x-min=10 y-min=-2 y-step=3 x-label="Time" {
                    grid-row 1 4
                    grid-row 2 5
                }
                heatmap-plot x-step="one"
                heatmap-plot { grid-row "one"; }
                heatmap-plot { scatter-point 0 0; }
                """);
        var inflater = Widgets.inflater();
        var heatmap = assertInstanceOf(HeatmapPlot.class, inflater.inflate(nodes.getFirst()));
        assertEquals(new NumericGrid(10, -2, 1, 3, List.of(List.of(1.0, 4.0), List.of(2.0, 5.0))), heatmap.grid());
        assertEquals("Time", heatmap.xLabel());
        assertEquals("Y", heatmap.yLabel());
        for (var node : nodes.subList(1, nodes.size())) {
            assertThrows(IllegalArgumentException.class, () -> inflater.inflate(node));
        }
        var impossibleEdges = new NumericGrid(0, 0, Double.MIN_VALUE, 1, List.of(List.of(1.0)));
        assertThrows(IllegalArgumentException.class, () -> new HeatmapPlot(impossibleEdges));
    }
}
