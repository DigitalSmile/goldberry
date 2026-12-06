package dev.goldberry.plot.markup;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A row of scalar data inside a heatmap or contour plot.
@Markup("grid-row")
public record GridRowNode(List<Double> values) implements Widget.Leaf {

    /// Copies the row's values.
    public GridRowNode {
        values = List.copyOf(values);
    }

    /// Inflates one nonempty row of finite scalar values.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        if (!children.isEmpty() || node.arguments().isEmpty()) {
            throw new IllegalArgumentException("grid-row needs one or more numeric arguments and no children");
        }
        return new GridRowNode(arguments(node));
    }

    /// Reads the regular grid shared by both plot nodes.
    public static NumericGrid grid(KdlNode node, List<Widget> children) {
        var rows = new ArrayList<List<Double>>(children.size());
        for (var child : children) {
            if (!(child instanceof GridRowNode(var values))) {
                throw new IllegalArgumentException(node.name() + " accepts only grid-row children");
            }
            rows.add(values);
        }
        return new NumericGrid(
                coordinate(node, "x-min", 0),
                coordinate(node, "y-min", 0),
                coordinate(node, "x-step", 1),
                coordinate(node, "y-step", 1),
                rows);
    }

    /// Reads finite positional numbers used for row data or contour levels.
    public static List<Double> arguments(KdlNode node) {
        var values = new ArrayList<Double>(node.arguments().size());
        for (var argument : node.arguments()) {
            if (!(argument instanceof KdlValue.Num(var value)) || !Double.isFinite(value)) {
                throw new IllegalArgumentException(node.name() + " arguments must be finite numbers");
            }
            values.add(value);
        }
        return values;
    }

    private static double coordinate(KdlNode node, String property, double fallback) {
        return switch (node.property(property).orElse(null)) {
            case null -> fallback;
            case KdlValue.Num(var value) -> value;
            default -> throw new IllegalArgumentException(node.name() + " " + property + " must be a number");
        };
    }
}
