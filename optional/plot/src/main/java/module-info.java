/// Scientific plots rendered by Goldberry's canvas.
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#charts).
module dev.goldberry.plot {

    requires transitive dev.goldberry.widgets;
    requires transitive static org.jspecify;

    exports dev.goldberry.plot.boxplot;
    exports dev.goldberry.plot.contour;
    exports dev.goldberry.plot.grid;
    exports dev.goldberry.plot.heatmap;
    exports dev.goldberry.plot.histogram;
    exports dev.goldberry.plot.scatter;

    opens dev.goldberry.plot.scatter to dev.goldberry.core;

    uses dev.goldberry.widgets.markup.WidgetCatalog;
}
