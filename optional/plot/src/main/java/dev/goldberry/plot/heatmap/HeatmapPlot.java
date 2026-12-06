package dev.goldberry.plot.heatmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.markup.GridRowNode;
import dev.goldberry.plot.view.Mark;
import dev.goldberry.plot.view.Mark.Cell;
import dev.goldberry.plot.view.PlotData;
import dev.goldberry.plot.view.PlotState;
import dev.goldberry.plot.view.PlotView;
import dev.goldberry.plot.view.Sample;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// Shows one coloured cell per scalar sample. The grid positions are cell
/// centres. The colour scale interpolates between the smallest and largest
/// values, with the middle colour for a constant grid. Inspect a cell with
/// the pointer or move through cells in row order with the keyboard.
///
/// Read more in [Charts](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param grid the scalar samples
/// @param xLabel the horizontal title, or empty to omit it
/// @param yLabel the vertical title, or empty to omit it
/// @param attributes the widget attributes, including its accessible name
@Markup("heatmap-plot")
public record HeatmapPlot(NumericGrid grid, String xLabel, String yLabel, Attributes attributes)
        implements Widget.Stateful, Attributed<HeatmapPlot> {

    /// Validates that each cell has finite and distinct edges.
    public HeatmapPlot {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(xLabel, "xLabel");
        Objects.requireNonNull(yLabel, "yLabel");
        Objects.requireNonNull(attributes, "attributes");
        if (grid.height() > 0) {
            validateEdges(grid.xMin(), grid.xStep(), grid.width());
            validateEdges(grid.yMin(), grid.yStep(), grid.height());
        }
    }

    /// A heatmap with the default X and Y labels.
    public HeatmapPlot(NumericGrid grid) {
        this(grid, "X", "Y", Attributes.NONE);
    }

    /// Returns a copy with the supplied axis titles.
    public HeatmapPlot withAxisLabels(String xLabel, String yLabel) {
        return new HeatmapPlot(grid, xLabel, yLabel, attributes);
    }

    @Override
    public HeatmapPlot withAttributes(Attributes value) {
        return new HeatmapPlot(grid, xLabel, yLabel, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new PlotState<HeatmapPlot>(HeatmapPlot::view, HeatmapPlot::grid);
    }

    /// Builds a heatmap from its `grid-row` children.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!node.arguments().isEmpty()) {
            throw new IllegalArgumentException("heatmap-plot accepts no positional arguments");
        }
        return new HeatmapPlot(
                GridRowNode.grid(node, children),
                Objects.requireNonNullElse(node.stringProperty("x-label"), "X"),
                Objects.requireNonNullElse(node.stringProperty("y-label"), "Y"),
                Attributes.of(node));
    }

    PlotView view() {
        var name = Labels.text(ToolkitLabel.HEATMAP_PLOT);
        if (grid.height() == 0) {
            return new PlotView("heatmap-plot", name, xLabel, yLabel, attributes, PlotData.empty());
        }

        var minimum = grid.minimumValue();
        var maximum = grid.maximumValue();
        var colour = new PlotAxis(minimum, maximum, List.of()).map(0, 1);
        var marks = new ArrayList<Mark>();
        var samples = new ArrayList<Sample>();
        var x = grid.xMin();
        var y = grid.yMin();
        var xName = xLabel.isBlank() ? "X" : xLabel;
        var yName = yLabel.isBlank() ? "Y" : yLabel;
        var xReadings = IntStream.range(0, grid.width())
                .mapToObj(column -> ", " + xName + " " + PlotAxis.number(grid.x(column)))
                .toList();
        for (var row = 0; row < grid.height(); row++) {
            var y1 = edge(y, grid.yStep(), row);
            var y2 = edge(y, grid.yStep(), row + 1);
            var yReading = ", " + yName + " " + PlotAxis.number(grid.y(row));
            for (var column = 0; column < grid.width(); column++) {
                var x1 = edge(x, grid.xStep(), column);
                var x2 = edge(x, grid.xStep(), column + 1);
                var value = grid.value(column, row);
                var display = "Value " + PlotAxis.number(value);
                var reading = display + xReadings.get(column) + yReading;
                marks.add(new Cell(x1, y1, x2, y2, colour.at(value)));
                samples.add(Sample.region(x1, y1, x2, y2, reading, display));
            }
        }
        var data = new PlotData(
                edge(x, grid.xStep(), 0),
                edge(x, grid.xStep(), grid.width()),
                edge(y, grid.yStep(), 0),
                edge(y, grid.yStep(), grid.height()),
                marks,
                samples);
        return new PlotView("heatmap-plot", name, xLabel, yLabel, attributes, data).withColorScale(minimum, maximum);
    }

    private static double edge(double origin, double step, int index) {
        return Math.fma(index - 0.5, step, origin);
    }

    private static void validateEdges(double origin, double step, int size) {
        var previous = edge(origin, step, 0);
        if (!Double.isFinite(previous)) {
            throw new IllegalArgumentException("heatmap cell edges must be finite and distinct");
        }
        for (var i = 1; i <= size; i++) {
            var next = edge(origin, step, i);
            if (!Double.isFinite(next) || next <= previous) {
                throw new IllegalArgumentException("heatmap cell edges must be finite and distinct");
            }
            previous = next;
        }
    }
}
