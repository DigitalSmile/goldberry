package dev.goldberry.plot.histogram;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

record HistogramBins(double low, double high, int count) {

    static List<HistogramBins> count(List<Double> values, int bins) {
        if (values.isEmpty()) {
            return List.of();
        }
        // Use the same boundary for both spellings of zero.
        var min = 0.0 + Collections.min(values);
        var max = 0.0 + Collections.max(values);
        if (min >= max) {
            var padding = Math.max(0.5, Math.ulp(min));
            return List.of(new HistogramBins(
                    Math.max(-Double.MAX_VALUE, min - padding),
                    Math.min(Double.MAX_VALUE, max + padding),
                    values.size()));
        }
        var edges = new ArrayList<Double>(bins + 1);
        edges.add(min);
        var span = max - min;
        for (var i = 1; i < bins; i++) {
            var fraction = (double) i / bins;
            var edge = Double.isFinite(span) ? Math.fma(fraction, span, min) : min * (1 - fraction) + max * fraction;
            if (edge > edges.getLast() && edge < max) {
                edges.add(0.0 + edge);
            }
        }
        edges.add(max);
        var counts = new int[edges.size() - 1];
        for (var value : values) {
            var found = Collections.binarySearch(edges, 0.0 + value);
            counts[found >= 0 ? Math.min(found, counts.length - 1) : -found - 2]++;
        }
        var result = new ArrayList<HistogramBins>(counts.length);
        for (var i = 0; i < counts.length; i++) {
            result.add(new HistogramBins(edges.get(i), edges.get(i + 1), counts[i]));
        }
        return List.copyOf(result);
    }
}
