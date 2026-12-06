package dev.goldberry.plot.contour;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.goldberry.plot.grid.NumericGrid;

/// The contour of a bilinearly interpolated grid, traced by cell.
final class MarchingSquares {

    record Point(double x, double y) {}

    record Segment(Point start, Point end) {}

    private MarchingSquares() {}

    static List<Segment> segments(NumericGrid grid, double level) {
        var segments = new LinkedHashSet<Segment>();
        for (var row = 1; row < grid.height(); row++) {
            for (var column = 1; column < grid.width(); column++) {
                traceCell(grid, column, row, level, segments);
            }
        }
        return List.copyOf(segments);
    }

    private static void traceCell(NumericGrid grid, int column, int row, double level, Set<Segment> segments) {
        var a = grid.value(column - 1, row - 1);
        var b = grid.value(column, row - 1);
        var c = grid.value(column, row);
        var d = grid.value(column - 1, row);
        var aHigh = a >= level;
        var bHigh = b >= level;
        var cHigh = c >= level;
        var dHigh = d >= level;
        if (aHigh == bHigh && bHigh == cHigh && cHigh == dHigh) {
            return;
        }

        var x1 = grid.x(column - 1);
        var x2 = grid.x(column);
        var y1 = grid.y(row - 1);
        var y2 = grid.y(row);
        var crossings = new ArrayList<Point>(4);
        if (aHigh != bHigh) {
            crossings.add(new Point(intersection(x1, x2, a, b, level), y1));
        }
        if (bHigh != cHigh) {
            crossings.add(new Point(x2, intersection(y1, y2, b, c, level)));
        }
        if (cHigh != dHigh) {
            crossings.add(new Point(intersection(x1, x2, d, c, level), y2));
        }
        if (dHigh != aHigh) {
            crossings.add(new Point(x1, intersection(y1, y2, a, d, level)));
        }

        if (crossings.size() == 2) {
            add(segments, crossings.getFirst(), crossings.getLast());
            return;
        }

        var bottom = crossings.get(0);
        var right = crossings.get(1);
        var top = crossings.get(2);
        var left = crossings.get(3);
        // The determinant determines which diagonal is connected by the bilinear surface.
        var saddle = determinant(a, b, c, d, level);
        if (saddle > 0) {
            add(segments, bottom, right);
            add(segments, top, left);
        } else if (saddle < 0) {
            add(segments, bottom, left);
            add(segments, right, top);
        } else {
            add(segments, bottom, top);
            add(segments, left, right);
        }
    }

    private static double intersection(double start, double end, double first, double last, double level) {
        var span = last - first;
        var fraction =
                Double.isFinite(span) ? (level - first) / span : (level / 2 - first / 2) / (last / 2 - first / 2);
        var distance = end - start;
        var position = Double.isFinite(distance)
                ? Math.fma(fraction, distance, start)
                : Math.fma(fraction, end, (1 - fraction) * start);
        return Math.clamp(position, start, end);
    }

    private static int determinant(double a, double b, double c, double d, double level) {
        var ac = (a - level) * (c - level);
        var bd = (b - level) * (d - level);
        var tolerance = 8 * Math.ulp(Math.max(ac, bd));
        if (Math.abs(ac - bd) > tolerance) {
            return Double.compare(ac, bd);
        }
        // Close products or overflow need the original binary values.
        var cut = new BigDecimal(level);
        var first = new BigDecimal(a).subtract(cut).multiply(new BigDecimal(c).subtract(cut));
        var second = new BigDecimal(b).subtract(cut).multiply(new BigDecimal(d).subtract(cut));
        return first.compareTo(second);
    }

    private static void add(Set<Segment> segments, Point start, Point end) {
        if (start.x() > end.x() || (start.x() == end.x() && start.y() > end.y())) {
            segments.add(new Segment(end, start));
        } else if (start.x() != end.x() || start.y() != end.y()) {
            segments.add(new Segment(start, end));
        }
    }
}
