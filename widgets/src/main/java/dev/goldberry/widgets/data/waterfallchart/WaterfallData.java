package dev.goldberry.widgets.data.waterfallchart;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/// Floating bar endpoints, including zero and the final total in the domain.
record WaterfallData(List<Bar> bars, double min, double max) {

    static final WaterfallData EMPTY = new WaterfallData(List.of(), 0, 0);
    private static final MathContext LABEL_PRECISION = new MathContext(12);

    record Bar(String label, double change, double start, double end, boolean total) {

        String reading() {
            return total
                    ? label + " " + number(end)
                    : label + " " + (change > 0 ? "+" : "") + number(change) + ", total " + number(end);
        }
    }

    static WaterfallData of(List<Double> changes, List<String> categories) {
        if (changes.isEmpty()) {
            return EMPTY;
        }
        var bars = new ArrayList<Bar>(changes.size() + 1);
        var running = 0.0;
        var min = 0.0;
        var max = 0.0;
        for (var i = 0; i < changes.size(); i++) {
            double delta = changes.get(i);
            var end = running + delta;
            var label = i < categories.size() ? categories.get(i) : "";
            bars.add(new Bar(label.isBlank() ? Integer.toString(i + 1) : label, delta, running, end, false));
            running = end;
            min = Math.min(min, running);
            max = Math.max(max, running);
        }
        bars.add(new Bar("Total", running, 0, running, true));
        return new WaterfallData(List.copyOf(bars), min, max);
    }

    /// A power of ten keeps ticks round while bounding the span used by Scale.
    double unit() {
        var magnitude = Math.max(-min, max);
        if (magnitude == 0) {
            return 1;
        }
        var power = Math.pow(10, Math.floor(Math.log10(magnitude)));
        return Double.isFinite(power) && power > 0 ? power : magnitude;
    }

    static String number(double value) {
        var decimal = BigDecimal.valueOf(value).round(LABEL_PRECISION).stripTrailingZeros();
        var magnitude = Math.abs(value);
        return magnitude >= 1e9 || (magnitude > 0 && magnitude < 1e-4) ? decimal.toString() : decimal.toPlainString();
    }
}
