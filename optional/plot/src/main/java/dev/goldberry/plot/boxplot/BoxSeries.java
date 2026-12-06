package dev.goldberry.plot.boxplot;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/// One named sample for a [BoxPlot].
///
/// The measurements are finite and nonempty. The list is copied and its
/// input order is retained. The plot sorts its own copy when summarizing it.
///
/// See the [Charts guide](https://goldberry.dev/docs/components/charts.html#charts).
///
/// @param name the nonblank category label
/// @param values the observed measurements
public record BoxSeries(String name, List<Double> values) {

    /// Validates and snapshots the sample.
    public BoxSeries {
        Objects.requireNonNull(name, "name");
        values = List.copyOf(values);
        if (name.isBlank() || values.isEmpty()) {
            throw new IllegalArgumentException("a box series needs a nonblank name and at least one measurement");
        }
        for (var value : values) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("box series measurements must be finite");
            }
        }
    }

    /// A named sample from bare numbers.
    public static BoxSeries of(String name, double... values) {
        return new BoxSeries(name, Arrays.stream(values).boxed().toList());
    }
}
