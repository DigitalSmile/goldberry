package dev.goldberry.widgets.data.waterfallchart;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.data.ChartParts;
import dev.goldberry.widgets.data.ChartStatus;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.linechart.geometry.PaintedGeometry;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A running total, with floating bars for the changes and a final bar from zero.
///
/// ```java
/// new WaterfallChart(Series.of("Variance", 100, -35, 18), List.of("Opening", "Costs", "Sales"));
/// ```
///
/// ```kdl
/// waterfall-chart {
///     series name="Variance" {
///         point "Opening" 100
///         point "Costs" -35
///         point "Sales" 18
///     }
/// }
/// ```
///
/// Changes accumulate in input order. Zero draws a mark at the previous total. A chart
/// with no changes shows the standard empty message. Non-finite changes and totals
/// outside the finite `double` range are rejected at construction.
///
/// Hover a bar or focus the plot and use the arrow keys to read its change and running
/// total. The widget is immutable. The point being read lives in the mounted plot.
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
///
/// @param series     the name and ordered signed changes
/// @param categories point labels. Missing or blank labels use the one-based point number
/// @param attributes styling, identity and the optional accessible name
@Markup("waterfall-chart")
public record WaterfallChart(Series series, List<String> categories, Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Attributed<WaterfallChart> {

    public WaterfallChart {
        Objects.requireNonNull(series, "series");
        categories = List.copyOf(categories);
        Objects.requireNonNull(attributes, "attributes");
        var running = 0.0;
        for (var delta : series.values()) {
            if (!Double.isFinite(delta)) {
                throw new IllegalArgumentException("a waterfall change needs a finite value");
            }
            running += delta;
            if (!Double.isFinite(running)) {
                throw new IllegalArgumentException("the waterfall running total exceeded the finite range");
            }
        }
    }

    /// A waterfall with optional labels for the changes.
    public WaterfallChart(Series series, List<String> categories) {
        this(series, categories, Attributes.NONE);
    }

    /// A waterfall with numbered changes.
    public WaterfallChart(Series series) {
        this(series, List.of());
    }

    @Override
    public String cssType() {
        return "waterfall-chart";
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
    public WaterfallChart withAttributes(Attributes value) {
        return new WaterfallChart(series, categories, value);
    }

    @Override
    public List<Widget> children() {
        var message = ChartParts.messageFor(ChartStatus.READY, !series.values().isEmpty());
        return message == null
                ? List.of(new Plot(series, categories, Objects.requireNonNullElse(attributes.name(), series.name())))
                : List.of(message);
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        return Box.of().style(style).children(children.toArray(Box[]::new));
    }

    /// Reads the single series and its point labels from markup.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var input = ChartParts.read(children);
        if (input.series().size() > 1) {
            throw new IllegalArgumentException("a waterfall chart needs a single series of changes");
        }
        var series = input.series().isEmpty()
                ? Series.of("Waterfall")
                : input.series().getFirst();
        return new WaterfallChart(series, input.categories(), Attributes.of(node));
    }

    private record Plot(Series series, List<String> categories, String name) implements Widget.Stateful {

        @Override
        public State<?> createState() {
            return new Selection();
        }
    }

    private static final class Selection extends State<Plot> {

        private final PaintedGeometry painted = new PaintedGeometry();
        private WaterfallData data = WaterfallData.EMPTY;
        private int selected = -1;

        @Override
        protected void initState() {
            rebuildData();
        }

        @Override
        protected void didUpdateWidget(Plot previous) {
            var current = widget();
            if (!previous.series().equals(current.series())
                    || !previous.categories().equals(current.categories())) {
                rebuildData();
            }
        }

        private void rebuildData() {
            data = WaterfallData.of(widget().series().values(), widget().categories());
            selected = -1;
            painted.paintedAs(null);
        }

        @Override
        public Widget build(BuildContext context) {
            return new WaterfallSurface(data, widget().name(), selected, painted, this::read, this::walk);
        }

        private boolean read(int index) {
            if (selected == index) {
                return false;
            }
            setState(() -> selected = index);
            return true;
        }

        private void walk(int step) {
            var last = data.bars().size() - 1;
            var next = selected == -1 ? (step < 0 ? last : 0) : Math.clamp(selected + step, 0, last);
            read(next);
        }
    }
}
