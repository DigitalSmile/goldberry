package dev.goldberry.plot.boxplot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.plot.axis.PlotAxis;
import dev.goldberry.plot.boxplot.markup.BoxSeriesNode;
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

/// Shows medians, quartiles, whiskers and outliers for named samples.
///
/// ```java
/// new BoxPlot(List.of(
///         BoxSeries.of("Control", 2, 3, 4, 5, 6, 7, 28),
///         BoxSeries.of("Trial", 4, 6, 7, 8, 10)));
/// ```
///
/// ```kdl
/// box-plot {
///     box-series "Control" 2 3 4 5 6 7 28
///     box-series "Trial" 4 6 7 8 10
/// }
/// ```
///
/// Quartiles are the medians of the two sorted halves, excluding the overall
/// median for an odd-sized sample. Whiskers end at the most distant observed
/// values within 1.5 times the interquartile range of their respective quartiles.
/// Observations outside those fences are individual points.
///
/// See the [Charts guide](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param series the named samples in display order, copied on construction
/// @param xLabel the horizontal axis title, or empty to omit it
/// @param yLabel the vertical axis title, or empty to omit it
/// @param attributes the widget attributes, including its accessible name
@Markup("box-plot")
public record BoxPlot(List<BoxSeries> series, String xLabel, String yLabel, Attributes attributes)
        implements Widget.Stateful, Attributed<BoxPlot> {

    private static final double HALF_BOX = 0.3;
    private static final double HALF_CAP = 0.15;

    /// Snapshots the supplied series.
    public BoxPlot {
        series = List.copyOf(series);
        Objects.requireNonNull(xLabel, "xLabel");
        Objects.requireNonNull(yLabel, "yLabel");
        Objects.requireNonNull(attributes, "attributes");
    }

    /// A box plot with the default Group and Value axis titles.
    public BoxPlot(List<BoxSeries> series) {
        this(series, "Group", "Value", Attributes.NONE);
    }

    /// A copy with the supplied axis titles.
    public BoxPlot withAxisLabels(String xLabel, String yLabel) {
        return new BoxPlot(series, xLabel, yLabel, attributes);
    }

    @Override
    public BoxPlot withAttributes(Attributes value) {
        return new BoxPlot(series, xLabel, yLabel, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new PlotState<BoxPlot>(BoxPlot::view, BoxPlot::series);
    }

    PlotView view() {
        var name = Labels.text(ToolkitLabel.BOX_PLOT);
        if (series.isEmpty()) {
            return new PlotView("box-plot", name, xLabel, yLabel, attributes, PlotData.empty());
        }
        var marks = new ArrayList<Mark>();
        var samples = new ArrayList<Sample>();
        var min = Double.MAX_VALUE;
        var max = -Double.MAX_VALUE;
        for (var i = 0; i < series.size(); i++) {
            var group = series.get(i);
            var summary = BoxSummary.of(group.values());
            var x = i + 1.0;
            var low = summary.lowerWhisker();
            var high = summary.upperWhisker();
            var q1 = summary.firstQuartile();
            var q3 = summary.thirdQuartile();
            var median = summary.median();
            min = Math.min(min, low);
            max = Math.max(max, high);
            marks.add(new Mark.Bar(x - HALF_BOX, q1, x + HALF_BOX, q3));
            marks.add(new Mark.Line(x, low, x, q1));
            marks.add(new Mark.Line(x, q3, x, high));
            marks.add(new Mark.Line(x - HALF_CAP, low, x + HALF_CAP, low));
            marks.add(new Mark.Line(x - HALF_CAP, high, x + HALF_CAP, high));
            marks.add(new Mark.Line(x - HALF_BOX, median, x + HALF_BOX, median));
            var display = group.name() + ", median " + PlotAxis.number(median);
            var reading = display + ", Q1 " + PlotAxis.number(q1) + ", Q3 " + PlotAxis.number(q3)
                    + ", whiskers " + PlotAxis.number(low) + " to " + PlotAxis.number(high)
                    + ", outliers " + summary.outliers().size();
            samples.add(
                    low == high
                            ? Sample.segment(x - HALF_BOX, median, x + HALF_BOX, median, reading, display)
                            : Sample.region(x - HALF_BOX, low, x + HALF_BOX, high, reading, display));
            for (var outlier : summary.outliers()) {
                min = Math.min(min, outlier);
                max = Math.max(max, outlier);
                marks.add(new Mark.Dot(x, outlier));
                samples.add(new Sample(x, outlier, group.name() + ", outlier " + PlotAxis.number(outlier)));
            }
        }
        return new PlotView(
                        "box-plot",
                        name,
                        xLabel,
                        yLabel,
                        attributes,
                        new PlotData(0.5, series.size() + 0.5, min, max, marks, samples))
                .withXLabels(series.stream().map(BoxSeries::name).toList());
    }

    /// Reads the named samples and optional axis titles.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!node.arguments().isEmpty()) {
            throw new IllegalArgumentException("box-plot accepts no positional arguments");
        }
        var groups = new ArrayList<BoxSeries>(children.size());
        for (var child : children) {
            if (!(child instanceof BoxSeriesNode(var series))) {
                throw new IllegalArgumentException("box-plot accepts only box-series children");
            }
            groups.add(series);
        }
        return new BoxPlot(
                groups,
                Objects.requireNonNullElse(node.stringProperty("x-label"), "Group"),
                Objects.requireNonNullElse(node.stringProperty("y-label"), "Value"),
                Attributes.of(node));
    }
}
