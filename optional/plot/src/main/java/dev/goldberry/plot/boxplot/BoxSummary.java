package dev.goldberry.plot.boxplot;

import java.util.ArrayList;
import java.util.List;

record BoxSummary(
        double lowerWhisker,
        double firstQuartile,
        double median,
        double thirdQuartile,
        double upperWhisker,
        List<Double> outliers) {

    static BoxSummary of(List<Double> values) {
        var sorted = new ArrayList<>(values);
        sorted.sort(Double::compare);
        var size = sorted.size();
        var midpoint = median(sorted, 0, size);
        if (size == 1) {
            return new BoxSummary(midpoint, midpoint, midpoint, midpoint, midpoint, List.of());
        }
        var half = size / 2;
        var q1 = median(sorted, 0, half);
        var q3 = median(sorted, size - half, size);
        var iqr = q3 - q1;
        var lowerFence = Math.fma(-1.5, iqr, q1);
        var upperFence = Math.fma(1.5, iqr, q3);
        var low = 0;
        while (sorted.get(low) < lowerFence) {
            low++;
        }
        var high = size - 1;
        while (sorted.get(high) > upperFence) {
            high--;
        }
        var outliers = new ArrayList<>(sorted.subList(0, low));
        outliers.addAll(sorted.subList(high + 1, size));
        return new BoxSummary(sorted.get(low), q1, midpoint, q3, sorted.get(high), List.copyOf(outliers));
    }

    private static double median(List<Double> sorted, int from, int to) {
        var count = to - from;
        var middle = from + count / 2;
        var right = sorted.get(middle);
        if (count % 2 != 0) {
            return right;
        }
        var left = sorted.get(middle - 1);
        var sum = left + right;
        return Double.isFinite(sum) ? sum / 2 : left / 2 + right / 2;
    }
}
