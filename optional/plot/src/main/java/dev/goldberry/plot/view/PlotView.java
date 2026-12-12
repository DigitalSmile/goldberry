package dev.goldberry.plot.view;

import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.goldberry.widget.attr.Attributes;

/// Immutable description shared by the mounted plotting surfaces.
public record PlotView(
        String cssType,
        String defaultName,
        String xLabel,
        String yLabel,
        Attributes attributes,
        PlotData data,
        List<String> xLabels,
        @Nullable ColorScale colorScale) {

    /// Starts with numeric ticks and the theme's series colour.
    public PlotView(
            String cssType, String defaultName, String xLabel, String yLabel, Attributes attributes, PlotData data) {
        this(cssType, defaultName, xLabel, yLabel, attributes, data, List.of(), null);
    }

    /// Replaces the numeric X tick labels with labels at positions 1 through N.
    public PlotView withXLabels(List<String> labels) {
        return new PlotView(cssType, defaultName, xLabel, yLabel, attributes, data, List.copyOf(labels), colorScale);
    }

    /// Adds a legend for marks coloured by a scalar value.
    public PlotView withColorScale(double min, double max) {
        return new PlotView(cssType, defaultName, xLabel, yLabel, attributes, data, xLabels, new ColorScale(min, max));
    }

    PlotView withAttributes(Attributes next) {
        return new PlotView(cssType, defaultName, xLabel, yLabel, next, data, xLabels, colorScale);
    }

    /// The scalar endpoints shown by the legend.
    public record ColorScale(double min, double max) {
        /// A single intensity, including either sign of zero.
        public boolean constant() {
            return min == max;
        }
    }
}
