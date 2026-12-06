package dev.goldberry.plot.grid;

import java.util.List;
import java.util.Objects;

/// A rectangular grid of finite scalar samples. Row zero lies at `yMin` and
/// column zero at `xMin`. The two spacings must be strictly positive.
/// The constructor copies every row. An empty list describes an empty grid.
///
/// Read more in [Charts](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param xMin X coordinate of the first column
/// @param yMin Y coordinate of the first row
/// @param xStep distance between columns
/// @param yStep distance between rows
/// @param rows sample values in increasing Y order, each row in increasing X order
public record NumericGrid(double xMin, double yMin, double xStep, double yStep, List<List<Double>> rows) {

    /// Validates the grid and takes an immutable snapshot of the rows.
    public NumericGrid {
        rows = rows.stream().map(List::copyOf).toList();
        var width = rows.isEmpty() ? 0 : rows.getFirst().size();
        for (var row : rows) {
            if (width == 0 || row.size() != width) {
                throw new IllegalArgumentException("grid needs nonempty rows of equal length");
            }
            for (var value : row) {
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("grid samples must be finite");
                }
            }
        }
        validateAxis(xMin, xStep, width);
        validateAxis(yMin, yStep, rows.size());
    }

    /// Number of columns, or zero for an empty grid.
    public int width() {
        return rows.isEmpty() ? 0 : rows.getFirst().size();
    }

    /// Number of rows.
    public int height() {
        return rows.size();
    }

    /// The X coordinate of an existing column.
    public double x(int column) {
        return Math.fma(Objects.checkIndex(column, width()), xStep, xMin);
    }

    /// The Y coordinate of an existing row.
    public double y(int row) {
        return Math.fma(Objects.checkIndex(row, height()), yStep, yMin);
    }

    /// The value at an existing column and row.
    public double value(int column, int row) {
        return rows.get(row).get(column);
    }

    /// The smallest sample. An empty grid has no minimum.
    public double minimumValue() {
        return rows.stream()
                .flatMapToDouble(row -> row.stream().mapToDouble(Double::doubleValue))
                .min()
                .orElseThrow();
    }

    /// The largest sample. An empty grid has no maximum.
    public double maximumValue() {
        return rows.stream()
                .flatMapToDouble(row -> row.stream().mapToDouble(Double::doubleValue))
                .max()
                .orElseThrow();
    }

    private static void validateAxis(double origin, double step, int count) {
        if (!Double.isFinite(origin) || !Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("grid coordinates need a finite origin and a finite positive step");
        }
        var previous = origin;
        for (var i = 1; i < count; i++) {
            var next = Math.fma(i, step, origin);
            if (!Double.isFinite(next) || next <= previous) {
                throw new IllegalArgumentException("grid coordinates must be finite and distinct");
            }
            previous = next;
        }
    }
}
