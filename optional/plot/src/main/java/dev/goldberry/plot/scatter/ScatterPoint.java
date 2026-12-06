package dev.goldberry.plot.scatter;

/// A point with two independent numeric coordinates for a [ScatterPlot].
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param x the finite horizontal coordinate
/// @param y the finite vertical coordinate
public record ScatterPoint(double x, double y) {

    /// @throws IllegalArgumentException if either coordinate is non-finite
    public ScatterPoint {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("scatter-point coordinates must be finite");
        }
    }
}
