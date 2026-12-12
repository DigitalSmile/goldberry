package dev.goldberry.widgets.data.view;

import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.data.ChartSpec;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.linechart.ChartLegend;

/// A chart's own box — the column its plot and legend sit in.
///
/// The half of a chart widget that is a *box* rather than a *state*. A chart is
/// stateful (see [ChartSpec]), and a stateful widget builds widgets instead of
/// producing a box, so this is what it builds: the same box the chart used to
/// render itself, with the same CSS type, the same `id` and the same classes.
///
/// **The box tree is unchanged**, which is the point of doing it this way rather
/// than wrapping the parts in a node of their own. `line-chart > chart-plot` is
/// still exactly that, every rule in `controls.css` still lands where it did,
/// and every golden image is still the same picture — a stateful widget occupies
/// an element and no box, so the only thing this added was a place to keep an
/// integer.
///
/// @param cssType    the chart's own type, from [ChartSpec#chartType()]
/// @param parts      the plot, and the legend when there is one
/// @param attributes the chart's, so a rule naming the chart still matches
public record ChartView(String cssType, List<Widget> parts, Attributes attributes)
        implements Widget.Leaf, Styled, Paints {

    /// The canonical constructor, written out so that the parameters taking null for a default can say so.
    public ChartView(String cssType, @Nullable List<Widget> parts, @Nullable Attributes attributes) {
        parts = List.copyOf(parts == null ? List.of() : parts);
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.cssType = cssType;
        this.parts = parts;
        this.attributes = attributes;
    }

    /// The plot alone for a single series, otherwise the plot and its key.
    public static List<Widget> parts(Widget plot, List<Series> series, int isolated, @Nullable IntConsumer onIsolate) {
        return series.size() > 1 ? List.of(plot, new ChartLegend(series, isolated, onIsolate)) : List.of(plot);
    }

    @Override
    public String cssType() {
        return cssType;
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
    public List<Widget> children() {
        return parts;
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        return Box.of().style(style).children(children.toArray(Box[]::new));
    }
}
