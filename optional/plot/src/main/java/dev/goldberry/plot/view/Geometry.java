package dev.goldberry.plot.view;

import java.util.List;

import dev.goldberry.plot.axis.PlotAxis.Mapping;

/// Pixel bounds and the same mappings for axes, marks and pointer readings.
record Geometry(double left, double top, double right, double bottom, Mapping x, Mapping y) {

    private static final double HIT_RADIUS = 8;

    double width() {
        return right - left;
    }

    double height() {
        return bottom - top;
    }

    double fractionX(double px) {
        return (px - left) / width();
    }

    double fractionY(double py) {
        return (bottom - py) / height();
    }

    boolean contains(double px, double py) {
        return left <= px && px <= right && top <= py && py <= bottom;
    }

    int nearest(List<Sample> samples, double px, double py) {
        if (!contains(px, py)) {
            return -1;
        }
        // shortcut: the hit scan is linear, add a spatial index when large point sets are supported.
        var index = -1;
        var limit = Double.POSITIVE_INFINITY;
        for (var i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            var distance = distanceSquared(sample, px, py);
            if (distance <= HIT_RADIUS * HIT_RADIUS && distance < limit) {
                index = i;
                limit = distance;
            }
        }
        return index;
    }

    private double distanceSquared(Sample sample, double px, double py) {
        var ax = x.at(sample.x1());
        var ay = y.at(sample.y1());
        var bx = x.at(sample.x2());
        if (sample.openRight() && (px < ax || px >= bx)) {
            return Double.POSITIVE_INFINITY;
        }
        var by = y.at(sample.y2());
        return switch (sample.kind()) {
            case POINT -> contains(ax, ay) ? squared(px - ax, py - ay) : Double.POSITIVE_INFINITY;
            case REGION ->
                px >= Math.min(ax, bx) && px <= Math.max(ax, bx) && py >= Math.min(ay, by) && py <= Math.max(ay, by)
                        ? 0
                        : Double.POSITIVE_INFINITY;
            case SEGMENT -> segmentDistance(ax, ay, bx - ax, by - ay, px, py);
        };
    }

    private double segmentDistance(double ax, double ay, double dx, double dy, double px, double py) {
        if ((dx == 0 && (ax < left || ax > right)) || (dy == 0 && (ay < top || ay > bottom))) {
            return Double.POSITIVE_INFINITY;
        }
        var leftT = dx == 0 ? 0 : (left - ax) / dx;
        var rightT = dx == 0 ? 1 : (right - ax) / dx;
        var topT = dy == 0 ? 0 : (top - ay) / dy;
        var bottomT = dy == 0 ? 1 : (bottom - ay) / dy;
        var first = Math.max(0, Math.max(Math.min(leftT, rightT), Math.min(topT, bottomT)));
        var last = Math.min(1, Math.min(Math.max(leftT, rightT), Math.max(topT, bottomT)));
        if (first > last) {
            return Double.POSITIVE_INFINITY;
        }
        var length = squared(dx, dy);
        var projection = length == 0 ? first : ((px - ax) * dx + (py - ay) * dy) / length;
        var t = Math.clamp(projection, first, last);
        return squared(px - (ax + dx * t), py - (ay + dy * t));
    }

    private static double squared(double x, double y) {
        return x * x + y * y;
    }
}
