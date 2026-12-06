package dev.goldberry.plot.axis;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

import dev.goldberry.widgets.data.plot.Scale;
import dev.goldberry.widgets.data.plot.Ticks;

/// A fitted numeric domain and its tick values.
public record PlotAxis(double min, double max, List<Double> ticks) {

    private static final MathContext TICK_PRECISION = new MathContext(12);

    /// Fits an ordered finite interval and keeps constant axes centred.
    public static PlotAxis fit(double min, double max) {
        if (min == max) {
            return new PlotAxis(min, max, List.of(min));
        }

        // Bound the tick search's arithmetic while keeping decimal steps.
        var magnitude = Math.max(Math.abs(min), Math.abs(max));
        var unit = Math.pow(10, Math.floor(Math.log10(magnitude)));
        if (unit == 0) {
            unit = magnitude;
        }
        var lo = min / unit;
        var hi = max / unit;
        if (hi - lo < 1e-6) {
            // The search indexes tick steps with ints. Use exact endpoints for close values.
            return new PlotAxis(min, max, List.of(min, max));
        }
        var decimalUnit = BigDecimal.valueOf(unit);
        var values = Ticks.extended(lo, hi, 5).values().stream()
                .filter(Double::isFinite)
                .mapToDouble(value -> {
                    var tick = BigDecimal.valueOf(value)
                            .round(TICK_PRECISION)
                            .multiply(decimalUnit)
                            .doubleValue();
                    return Double.compare(tick, -0.0) == 0 ? 0.0 : tick;
                })
                .filter(Double::isFinite)
                .distinct()
                .boxed()
                .toList();
        return values.size() < 2
                ? new PlotAxis(min, max, List.of(min, max))
                : new PlotAxis(Math.min(min, values.getFirst()), Math.max(max, values.getLast()), values);
    }

    /// Maps the domain to logical pixels, with headroom for a span larger than a double.
    public Mapping map(double first, double last) {
        var divisor = Double.isInfinite(max - min) ? 2 : 1;
        return new Mapping(Scale.linear(min / divisor, max / divisor, first, last), divisor);
    }

    /// Labels within a visible slice of the fitted range.
    public List<Double> visibleTicks(double start, double span) {
        if (span >= 1 || min == max) {
            return ticks;
        }
        var low = interpolate(start);
        var high = interpolate(start + span);
        var visible = fit(low, high).ticks().stream()
                .filter(value -> value >= low && value <= high)
                .toList();
        return visible.isEmpty() ? List.of(low) : visible;
    }

    private double interpolate(double fraction) {
        if (fraction <= 0) {
            return min;
        }
        if (fraction >= 1) {
            return max;
        }
        var span = max - min;
        return Double.isFinite(span) ? Math.fma(span, fraction, min) : Math.fma(max, fraction, min * (1 - fraction));
    }

    /// Formats a tick or coordinate without dropping digits from the input value.
    public static String number(double value) {
        var decimal = BigDecimal.valueOf(value).stripTrailingZeros();
        var magnitude = Math.abs(value);
        return magnitude >= 1e9 || (magnitude > 0 && magnitude < 1e-4) ? decimal.toString() : decimal.toPlainString();
    }

    /// A shared transform for rendering and hit testing.
    public record Mapping(Scale scale, int divisor) {

        /// Where a coordinate maps to on the plot.
        public double at(double value) {
            return scale.at(value / divisor);
        }
    }
}
