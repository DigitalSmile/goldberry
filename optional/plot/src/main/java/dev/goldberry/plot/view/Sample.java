package dev.goldberry.plot.view;

/// A readable point, rectangle or line segment in a plot.
public record Sample(double x1, double y1, double x2, double y2, String reading, String display, Kind kind) {

    /// A point reading and its shorter visible text.
    public Sample(double x, double y, String reading, String display) {
        this(x, y, x, y, reading, display, Kind.POINT);
    }

    /// A point with the same reading in the plot and semantics.
    public Sample(double x, double y, String reading) {
        this(x, y, reading, reading);
    }

    /// A rectangle that can be inspected anywhere inside its bounds.
    public static Sample region(double x1, double y1, double x2, double y2, String reading) {
        return region(x1, y1, x2, y2, reading, reading);
    }

    /// A rectangle with a separate visible reading.
    public static Sample region(double x1, double y1, double x2, double y2, String reading, String display) {
        return new Sample(x1, y1, x2, y2, reading, display, Kind.REGION);
    }

    /// A stroke that can be inspected along its length.
    public static Sample segment(double x1, double y1, double x2, double y2, String reading) {
        return segment(x1, y1, x2, y2, reading, reading);
    }

    /// A stroke with a separate visible reading.
    public static Sample segment(double x1, double y1, double x2, double y2, String reading, String display) {
        return new Sample(x1, y1, x2, y2, reading, display, Kind.SEGMENT);
    }

    double x() {
        return midpoint(x1, x2);
    }

    double y() {
        return midpoint(y1, y2);
    }

    private static double midpoint(double a, double b) {
        var distance = b - a;
        return Double.isFinite(distance) ? a + distance / 2 : a / 2 + b / 2;
    }

    /// The geometry used to pick and highlight the sample.
    public enum Kind {
        /// A point marker.
        POINT,

        /// A rectangular bin, box or cell.
        REGION,

        /// A contour stroke.
        SEGMENT
    }
}
