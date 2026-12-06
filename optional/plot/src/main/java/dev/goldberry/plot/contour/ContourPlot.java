package dev.goldberry.plot.contour;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.markup.GridRowNode;
import dev.goldberry.plot.view.Mark;
import dev.goldberry.plot.view.Mark.Line;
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

/// Shows isolines interpolated between scalar samples on a regular grid.
/// Each level uses its position on the grid's value scale for colour.
/// Pass an empty level list to draw the midpoint level of a varying grid.
/// A constant field has no isolated contour lines.
///
/// Read more in [Charts](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param grid the scalar samples, as intersections of the grid lines
/// @param levels distinct finite values for which to draw a contour
/// @param xLabel the horizontal title, or empty to omit it
/// @param yLabel the vertical title, or empty to omit it
/// @param attributes the widget attributes, including its accessible name
@Markup("contour-plot")
public record ContourPlot(NumericGrid grid, List<Double> levels, String xLabel, String yLabel, Attributes attributes)
        implements Widget.Stateful, Attributed<ContourPlot> {

    /// Validates the contour levels and takes an immutable snapshot.
    public ContourPlot {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(xLabel, "xLabel");
        Objects.requireNonNull(yLabel, "yLabel");
        Objects.requireNonNull(attributes, "attributes");
        if (grid.height() > 0 && (grid.height() < 2 || grid.width() < 2)) {
            throw new IllegalArgumentException("a contour plot needs at least two rows and two columns");
        }
        levels = List.copyOf(levels);
        var seen = new HashSet<Double>();
        for (var level : levels) {
            Double normalized = level == 0 ? Double.valueOf(0) : level;
            if (!Double.isFinite(level) || !seen.add(normalized)) {
                throw new IllegalArgumentException("contour levels must be finite and distinct");
            }
        }
    }

    /// A contour plot with the default X and Y labels.
    public ContourPlot(NumericGrid grid, List<Double> levels) {
        this(grid, levels, "X", "Y", Attributes.NONE);
    }

    /// Returns a copy with the supplied axis titles.
    public ContourPlot withAxisLabels(String xLabel, String yLabel) {
        return new ContourPlot(grid, levels, xLabel, yLabel, attributes);
    }

    @Override
    public ContourPlot withAttributes(Attributes value) {
        return new ContourPlot(grid, levels, xLabel, yLabel, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new PlotState<ContourPlot>(ContourPlot::view, plot -> List.of(plot.grid, plot.levels));
    }

    /// Reads optional positional levels and the `grid-row` children.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        return new ContourPlot(
                GridRowNode.grid(node, children),
                GridRowNode.arguments(node),
                Objects.requireNonNullElse(node.stringProperty("x-label"), "X"),
                Objects.requireNonNullElse(node.stringProperty("y-label"), "Y"),
                Attributes.of(node));
    }

    PlotView view() {
        var name = Labels.text(ToolkitLabel.CONTOUR_PLOT);
        if (grid.height() == 0) {
            return new PlotView("contour-plot", name, xLabel, yLabel, attributes, PlotData.empty());
        }

        var minimum = grid.minimumValue();
        var maximum = grid.maximumValue();
        var colour = new PlotAxis(minimum, maximum, List.of()).map(0, 1);
        var marks = new ArrayList<Mark>();
        var samples = new ArrayList<Sample>();
        var activeLevels = levels.isEmpty() && minimum != maximum ? List.of(midpoint(minimum, maximum)) : levels;
        for (var level : activeLevels) {
            if (level <= minimum || level > maximum) {
                continue;
            }
            var intensity = colour.at(level);
            var reading = "Level " + PlotAxis.number(level);
            for (var segment : MarchingSquares.segments(grid, level)) {
                var start = segment.start();
                var end = segment.end();
                marks.add(new Line(start.x(), start.y(), end.x(), end.y(), intensity));
                samples.add(Sample.segment(start.x(), start.y(), end.x(), end.y(), reading));
            }
        }

        var data = new PlotData(
                grid.xMin(), grid.x(grid.width() - 1), grid.yMin(), grid.y(grid.height() - 1), marks, samples);
        var view = new PlotView("contour-plot", name, xLabel, yLabel, attributes, data);
        return marks.isEmpty() ? view : view.withColorScale(minimum, maximum);
    }

    private static double midpoint(double minimum, double maximum) {
        var span = maximum - minimum;
        var middle = Double.isFinite(span) ? minimum + span / 2 : minimum / 2 + maximum / 2;
        return Math.max(middle, Math.nextUp(minimum));
    }
}
