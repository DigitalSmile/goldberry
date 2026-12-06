package dev.goldberry.plot.scatter;

import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;

/// The scientific plots' default size and focus style.
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#charts).
public final class PlotStyles {

    private PlotStyles() {}

    /// The toolkit-base stylesheet to add to an application that uses scientific plots.
    public static Stylesheet stylesheet() {
        return Stylesheet.resource(CascadeLayer.TOOLKIT_BASE, PlotStyles.class, "plot.css");
    }
}
