package dev.goldberry.plot.view;

/// A point, stroke, or rectangle placed in data coordinates.
public sealed interface Mark permits Mark.Dot, Mark.Line, Mark.Bar, Mark.Cell {

    /// A marker centred at a pair of coordinates.
    record Dot(double x, double y) implements Mark {}

    /// A stroke with an optional colour-scale position from zero to one.
    record Line(double x1, double y1, double x2, double y2, double intensity) implements Mark {

        /// A stroke in the foreground colour.
        public Line(double x1, double y1, double x2, double y2) {
            this(x1, y1, x2, y2, -1);
        }
    }

    /// A rectangle in the series colour.
    record Bar(double x1, double y1, double x2, double y2) implements Mark {}

    /// A rectangle coloured by a value from zero to one.
    record Cell(double x1, double y1, double x2, double y2, double intensity) implements Mark {}
}
