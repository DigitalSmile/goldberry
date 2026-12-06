package dev.goldberry.plot.scatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.plot.markup.ScatterPointNode;
import dev.goldberry.plot.view.Mark;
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

/// A set of independent markers on linear numeric axes. Add [PlotStyles] to
/// the application's stylesheets for the default size and focus ring.
///
/// ```java
/// new ScatterPlot(List.of(new ScatterPoint(0.5, 4), new ScatterPoint(2.5, 9)))
///         .withAxisLabels("Time (s)", "Distance (m)");
/// ```
///
/// Tab focuses a nonempty plot. Left and Right walk the points in input order,
/// Home and End go to the ends, and Escape clears the reading. The pointer
/// reads the nearest marker within eight logical pixels. The plot saves no
/// readings or viewport changes across replacement of the points.
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param points the points in keyboard navigation order, copied on construction
/// @param xLabel the horizontal axis title, or empty to omit it
/// @param yLabel the vertical axis title, or empty to omit it
/// @param attributes the plot's widget attributes, including its accessible name
@Markup("scatter-plot")
public record ScatterPlot(List<ScatterPoint> points, String xLabel, String yLabel, Attributes attributes)
        implements Widget.Stateful, Attributed<ScatterPlot> {

    /// Copies the points and requires non-null labels and attributes.
    public ScatterPlot {
        points = List.copyOf(points);
        Objects.requireNonNull(xLabel, "xLabel");
        Objects.requireNonNull(yLabel, "yLabel");
        Objects.requireNonNull(attributes, "attributes");
    }

    /// A plot with the default X and Y labels.
    public ScatterPlot(List<ScatterPoint> points) {
        this(points, "X", "Y", Attributes.NONE);
    }

    /// Returns a copy with the supplied axis titles.
    public ScatterPlot withAxisLabels(String xLabel, String yLabel) {
        return new ScatterPlot(points, xLabel, yLabel, attributes);
    }

    @Override
    public ScatterPlot withAttributes(Attributes value) {
        return new ScatterPlot(points, xLabel, yLabel, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new PlotState<ScatterPlot>(ScatterPlot::view, ScatterPlot::points);
    }

    /// Builds a `scatter-plot` from its `scatter-point` children and optional
    /// `x-label` and `y-label` properties.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!node.arguments().isEmpty()) {
            throw new IllegalArgumentException("scatter-plot accepts no positional arguments");
        }
        var points = new ArrayList<ScatterPoint>(children.size());
        for (var child : children) {
            if (!(child instanceof ScatterPointNode(var point))) {
                throw new IllegalArgumentException("scatter-plot accepts only scatter-point children");
            }
            points.add(point);
        }
        return new ScatterPlot(
                points,
                Objects.requireNonNullElse(node.stringProperty("x-label"), "X"),
                Objects.requireNonNullElse(node.stringProperty("y-label"), "Y"),
                Attributes.of(node));
    }

    private PlotView view() {
        return new PlotView("scatter-plot", Labels.text(ToolkitLabel.SCATTER_PLOT), xLabel, yLabel, attributes, data());
    }

    private PlotData data() {
        if (points.isEmpty()) {
            return PlotData.empty();
        }
        var minX = points.getFirst().x();
        var maxX = minX;
        var minY = points.getFirst().y();
        var maxY = minY;
        var marks = new ArrayList<Mark>(points.size());
        var samples = new ArrayList<Sample>(points.size());
        var xName = xLabel.isBlank() ? "X" : xLabel;
        var yName = yLabel.isBlank() ? "Y" : yLabel;
        for (var point : points) {
            minX = Math.min(minX, point.x());
            maxX = Math.max(maxX, point.x());
            minY = Math.min(minY, point.y());
            maxY = Math.max(maxY, point.y());
            marks.add(new Mark.Dot(point.x(), point.y()));
            var x = PlotAxis.number(point.x());
            var y = PlotAxis.number(point.y());
            samples.add(new Sample(
                    point.x(), point.y(), xName + " " + x + ", " + yName + " " + y, "(" + x + ", " + y + ")"));
        }
        return new PlotData(minX, maxX, minY, maxY, marks, samples);
    }
}
