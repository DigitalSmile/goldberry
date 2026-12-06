package dev.goldberry.plot.markup;

import java.util.List;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.plot.scatter.ScatterPoint;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// The `scatter-point x y` data child of a scatter plot.
@Markup("scatter-point")
public record ScatterPointNode(ScatterPoint point) implements Widget.Leaf {

    /// Reads the two coordinates of a leaf data node.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var args = node.arguments();
        if (!children.isEmpty()
                || args.size() != 2
                || !(args.getFirst() instanceof KdlValue.Num x)
                || !(args.getLast() instanceof KdlValue.Num y)) {
            throw new IllegalArgumentException("scatter-point needs two numeric arguments and no children");
        }
        return new ScatterPointNode(new ScatterPoint(x.value(), y.value()));
    }
}
