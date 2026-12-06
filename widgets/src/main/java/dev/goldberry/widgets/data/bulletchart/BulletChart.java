package dev.goldberry.widgets.data.bulletchart;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Painter;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;
import dev.goldberry.widgets.text.Text;
import dev.goldberry.widgets.text.TextRank;

/// A horizontal comparison of one actual reading with its target and three ranges.
/// The application supplies a fixed scale. The chart shows the exact readings and
/// range boundaries as text and exposes them in its figure name. It has no input.
///
/// ```kdl
/// bullet-chart "Service uptime" actual=86 target=90 min=0 max=100 low=60 high=80
/// ```
///
/// @param label      the nonblank name of the measure
/// @param actual     the bar's endpoint, from `min` through `max`
/// @param target     the marker position, from `min` through `max`
/// @param min        the fixed scale's lower limit
/// @param max        the fixed scale's upper limit
/// @param low        the end of the lower band, strictly inside the scale
/// @param high       the start of the upper band, after `low` and below `max`
/// @param attributes the widget's common attributes
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("bullet-chart")
public record BulletChart(
        String label,
        double actual,
        double target,
        double min,
        double max,
        double low,
        double high,
        Attributes attributes)
        implements Widget.Leaf, Attributed<BulletChart>, Styled, Paints, Semantics {

    public BulletChart {
        if (label.isBlank()) {
            throw new IllegalArgumentException("a bullet chart needs a label");
        }
        if (!Double.isFinite(max - min) || !(min < low && low < high && high < max)) {
            throw new IllegalArgumentException("a bullet chart needs finite boundaries with min < low < high < max");
        }
        if (!(actual >= min && actual <= max && target >= min && target <= max)) {
            throw new IllegalArgumentException("bullet chart actual and target must be within its scale");
        }
        Objects.requireNonNull(attributes, "attributes");
    }

    /// Builds a bullet chart with the supplied scale and no common attributes.
    public BulletChart(String label, double actual, double target, double min, double max, double low, double high) {
        this(label, actual, target, min, max, low, high, Attributes.NONE);
    }

    @Override
    public BulletChart withAttributes(Attributes value) {
        return new BulletChart(label, actual, target, min, max, low, high, value);
    }

    @Override
    public @Nullable String id() {
        return attributes.id();
    }

    @Override
    public Set<String> classes() {
        return attributes.classes();
    }

    @Override
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public String cssType() {
        return "bullet-chart";
    }

    @Override
    public Role role() {
        return Role.FIGURE;
    }

    @Override
    public String accessibleName() {
        return Objects.requireNonNullElse(attributes.name(), label) + ". " + valuesText() + ". " + bandsText();
    }

    @Override
    public List<Widget> children() {
        return List.of(
                new Text(label, Attributes.NONE.classes("bullet-chart-label")).style(TextRank.HEADING),
                new Text(valuesText(), Attributes.NONE.classes("bullet-chart-values")),
                new Plot(fraction(actual), fraction(target), fraction(low), fraction(high)),
                new Text(bandsText(), Attributes.NONE.classes("bullet-chart-bands")).style(TextRank.CAPTION));
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        return Box.of().children(boxes.toArray(Box[]::new)).style(style).direction(FlexDirection.COLUMN);
    }

    private float fraction(double value) {
        return (float) ((value - min) / (max - min));
    }

    private String valuesText() {
        return "Actual " + number(actual) + " · Target " + number(target);
    }

    private String bandsText() {
        return "Lower " + number(min) + " to " + number(low)
                + " · Middle " + number(low) + " to " + number(high)
                + " · Upper " + number(high) + " to " + number(max);
    }

    private static String number(double value) {
        if (value == 0) {
            return "0";
        }
        var text = Double.toString(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    /// Inflates one labeled measure. `min` and `max` default to 0 and 100.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (node.arguments().size() != 1
                || !(node.arguments().getFirst() instanceof KdlValue.Str(String label))
                || !children.isEmpty()) {
            throw new IllegalArgumentException("a bullet-chart needs one text label and no children");
        }
        return new BulletChart(
                label,
                number(node, "actual", Double.NaN),
                number(node, "target", Double.NaN),
                number(node, "min", 0),
                number(node, "max", 100),
                number(node, "low", Double.NaN),
                number(node, "high", Double.NaN),
                Attributes.of(node));
    }

    private static double number(KdlNode node, String name, double fallback) {
        return node.property(name)
                .map(value -> {
                    if (value instanceof KdlValue.Num(double number)) {
                        return number;
                    }
                    throw new IllegalArgumentException("bullet-chart " + name + " must be a number");
                })
                .orElse(fallback);
    }

    private record Plot(float actual, float target, float low, float high) implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "bullet-chart-plot";
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of()
                    .style(style)
                    .painting(new PlotPainter(
                            this,
                            context.color("--gb-bullet-low", 0xFFD8DEE9),
                            context.color("--gb-bullet-middle", 0xFFAEB9CA),
                            context.color("--gb-bullet-high", 0xFF8290A6),
                            context.color("--gb-bullet-actual", style.color()),
                            context.color("--gb-bullet-target", 0xFF2B70C8)));
        }
    }

    private record PlotPainter(
            Plot plot, int lowColor, int middleColor, int highColor, int actualColor, int targetColor)
            implements Painter {

        @Override
        public void paint(Frame frame, LogicalSize size) {
            float width = size.width();
            float height = size.height();
            float lowEnd = width * plot.low();
            float highStart = width * plot.high();
            frame.fillRect(0, 0, lowEnd, height, lowColor);
            frame.fillRect(lowEnd, 0, highStart - lowEnd, height, middleColor);
            frame.fillRect(highStart, 0, width - highStart, height, highColor);
            frame.fillRect(0, height * 0.30f, width * plot.actual(), height * 0.40f, actualColor);
            float markerWidth = Math.min(2, width);
            float target = Math.clamp(width * plot.target() - markerWidth / 2, 0, width - markerWidth);
            frame.fillRect(target, 0, markerWidth, height, targetColor);
        }
    }
}
