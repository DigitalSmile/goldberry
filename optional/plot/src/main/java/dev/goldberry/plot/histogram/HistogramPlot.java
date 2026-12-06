package dev.goldberry.plot.histogram;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.plot.axis.PlotAxis;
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

/// A frequency histogram of finite measurements on a linear value axis.
///
/// ```java
/// new HistogramPlot(List.of(1.0, 4.0, 5.0, 5.0, 8.0), 4)
///         .withAxisLabels("Value", "Count");
/// ```
///
/// ```kdl
/// histogram-plot 1 4 5 5 8 bins=4 x-label="Value" y-label="Count"
/// ```
///
/// Bin widths are equal across the observed range, up to rounding. Each bin
/// includes its lower bound. Only the last bin includes its upper bound. Boundaries
/// that round to the same value are merged. Constant data produces one bin with
/// half-width at least 0.5 or one ULP, clipped at the finite limits of a double.
/// Empty data shows a message and has no points to inspect.
///
/// See the [Charts guide](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param values the finite measurements, copied on construction
/// @param bins the requested bin count, from 1 to 256
/// @param xLabel the horizontal axis title, or empty to omit it
/// @param yLabel the vertical axis title, or empty to omit it
/// @param attributes the widget attributes, including its accessible name
@Markup("histogram-plot")
public record HistogramPlot(List<Double> values, int bins, String xLabel, String yLabel, Attributes attributes)
        implements Widget.Stateful, Attributed<HistogramPlot> {

    private static final int DEFAULT_BINS = 10;

    private record DataKey(List<Double> values, int bins) {}

    /// Validates and snapshots the measurements.
    public HistogramPlot {
        values = List.copyOf(values);
        if (bins < 1 || bins > 256) {
            throw new IllegalArgumentException("a histogram needs between 1 and 256 bins");
        }
        for (var value : values) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("histogram measurements must be finite");
            }
        }
        Objects.requireNonNull(xLabel, "xLabel");
        Objects.requireNonNull(yLabel, "yLabel");
        Objects.requireNonNull(attributes, "attributes");
    }

    /// A histogram with ten requested bins.
    public HistogramPlot(List<Double> values) {
        this(values, DEFAULT_BINS);
    }

    /// A histogram with the specified bin count and default Value and Count titles.
    public HistogramPlot(List<Double> values, int bins) {
        this(values, bins, "Value", "Count", Attributes.NONE);
    }

    /// A copy with the supplied axis titles.
    public HistogramPlot withAxisLabels(String xLabel, String yLabel) {
        return new HistogramPlot(values, bins, xLabel, yLabel, attributes);
    }

    @Override
    public HistogramPlot withAttributes(Attributes value) {
        return new HistogramPlot(values, bins, xLabel, yLabel, value);
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public State<?> createState() {
        return new PlotState<HistogramPlot>(HistogramPlot::view, plot -> new DataKey(plot.values(), plot.bins()));
    }

    PlotView view() {
        var name = Labels.text(ToolkitLabel.HISTOGRAM_PLOT);
        var counts = HistogramBins.count(values, bins);
        if (counts.isEmpty()) {
            return new PlotView("histogram-plot", name, xLabel, yLabel, attributes, PlotData.empty());
        }
        var marks = new ArrayList<Mark>(counts.size());
        var samples = new ArrayList<Sample>(counts.size());
        var maximum = 0;
        var previousCount = 0;
        for (var bin : counts) {
            maximum = Math.max(maximum, bin.count());
            var closing = bin.equals(counts.getLast()) ? "]" : ")";
            var reading = "[" + PlotAxis.number(bin.low()) + ", " + PlotAxis.number(bin.high()) + closing + ": "
                    + bin.count();
            var display = "Count " + bin.count();
            if (bin.count() > 0) {
                marks.add(new Mark.Bar(bin.low(), 0, bin.high(), bin.count()));
                if (bin.count() == previousCount) {
                    marks.add(new Mark.Line(bin.low(), 0, bin.low(), bin.count()));
                }
                samples.add(Sample.region(bin.low(), 0, bin.high(), bin.count(), reading, display));
            } else {
                samples.add(Sample.segment(bin.low(), 0, bin.high(), 0, reading, display));
            }
            previousCount = bin.count();
        }
        return new PlotView(
                "histogram-plot",
                name,
                xLabel,
                yLabel,
                attributes,
                new PlotData(counts.getFirst().low(), counts.getLast().high(), 0, maximum, marks, samples));
    }

    /// Reads the numeric samples, optional bin count, and axis titles.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty()) {
            throw new IllegalArgumentException("histogram-plot accepts no children");
        }
        var values = new ArrayList<Double>(node.arguments().size());
        for (var argument : node.arguments()) {
            if (!(argument instanceof KdlValue.Num value)) {
                throw new IllegalArgumentException("histogram-plot accepts only numeric arguments");
            }
            values.add(value.value());
        }
        var binCount = node.property("bins")
                .map(value -> {
                    if (!(value instanceof KdlValue.Num number)) {
                        throw new IllegalArgumentException("histogram-plot bins must be a whole number");
                    }
                    return number.asInt();
                })
                .orElse(DEFAULT_BINS);
        return new HistogramPlot(
                values,
                binCount,
                Objects.requireNonNullElse(node.stringProperty("x-label"), "Value"),
                Objects.requireNonNullElse(node.stringProperty("y-label"), "Count"),
                Attributes.of(node));
    }
}
