package dev.goldberry.plot.boxplot.markup;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.plot.boxplot.BoxSeries;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// The named measurement sample in a `box-plot`.
@Markup("box-series")
public record BoxSeriesNode(BoxSeries series) implements Widget.Leaf {

    /// Reads one string argument, followed by its numeric measurements.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var arguments = node.arguments();
        if (!children.isEmpty() || arguments.isEmpty() || !(arguments.getFirst() instanceof KdlValue.Str name)) {
            throw new IllegalArgumentException("box-series needs a name, numeric measurements, and no children");
        }
        var values = new ArrayList<Double>(arguments.size() - 1);
        for (var argument : arguments.subList(1, arguments.size())) {
            if (!(argument instanceof KdlValue.Num value)) {
                throw new IllegalArgumentException("box-series accepts only numeric measurements");
            }
            values.add(value.value());
        }
        return new BoxSeriesNode(new BoxSeries(name.value(), values));
    }
}
