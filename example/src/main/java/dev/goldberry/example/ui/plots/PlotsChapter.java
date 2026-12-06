package dev.goldberry.example.ui.plots;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.ui.gallery.GalleryContext;
import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.example.ui.gallery.cards.Wall;
import dev.goldberry.plot.boxplot.BoxPlot;
import dev.goldberry.plot.boxplot.BoxSeries;
import dev.goldberry.plot.contour.ContourPlot;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.heatmap.HeatmapPlot;
import dev.goldberry.plot.histogram.HistogramPlot;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;

/// The Plots screen compares measurements, distributions and a sampled field.
public record PlotsChapter(GalleryContext context) implements Widget.Stateless {

    static final DocLink GUIDE = DocLink.to("components/charts", "charts");

    private static final List<Double> CONTROL =
            List.of(15.0, 16.0, 16.0, 17.0, 17.0, 18.0, 19.0, 19.0, 20.0, 20.0, 21.0, 21.0, 31.0);
    private static final List<Double> TREATED =
            List.of(19.0, 20.0, 21.0, 21.0, 22.0, 22.0, 23.0, 24.0, 24.0, 25.0, 26.0, 26.0, 27.0);
    private static final NumericGrid SCAN = new NumericGrid(
            0,
            0,
            1,
            1,
            IntStream.rangeClosed(0, 16)
                    .mapToObj(y -> IntStream.rangeClosed(0, 24)
                            .mapToObj(x -> reading(x, y))
                            .toList())
                    .toList());

    @Override
    public Widget build(BuildContext buildContext) {
        return Wall.of(
                "plots",
                "Plots",
                "Drag to pan and zoom with Ctrl+wheel or a trackpad pinch. With a plot focused, press + or − to zoom,"
                        + " Shift+arrow to pan, and 0 to reset.",
                GUIDE,
                List.of(
                        context.documents().document("scientific-scatter.kdl"),
                        histogram(),
                        box(),
                        heatmap(),
                        contour()));
    }

    private static Widget histogram() {
        return new ShowcaseCard(
                        "histogram-card",
                        "Histogram",
                        "Count simulated particle diameters from both samples in six equal-width bins.",
                        GUIDE)
                .of(new HistogramPlot(
                                Stream.concat(CONTROL.stream(), TREATED.stream())
                                        .toList(),
                                6)
                        .withAxisLabels("Diameter (µm)", "Count")
                        .withAttributes(Attributes.NONE.id("diameter-histogram").name("Particle diameter histogram")));
    }

    private static Widget box() {
        return new ShowcaseCard(
                        "box-plot-card",
                        "Box plot",
                        "Compare the middle half of each sample and spot the high outlier in the control group.",
                        GUIDE)
                .of(new BoxPlot(List.of(new BoxSeries("Control", CONTROL), new BoxSeries("Treated", TREATED)))
                        .withAxisLabels("Sample", "Diameter (µm)")
                        .withAttributes(Attributes.NONE.id("diameter-boxes").name("Particle diameters by sample")));
    }

    private static Widget heatmap() {
        return new ShowcaseCard(
                        "heatmap-card",
                        "Heatmap",
                        "Colour shows signal strength at each position in a simulated scan.",
                        GUIDE)
                .of(new HeatmapPlot(SCAN)
                        .withAxisLabels("Scan x (mm)", "Scan y (mm)")
                        .withAttributes(Attributes.NONE.id("signal-heatmap").name("Scan signal heatmap")));
    }

    private static Widget contour() {
        return new ShowcaseCard(
                        "contour-card",
                        "Contour plot",
                        "See where the same scan reaches signal levels 1.5, 3, 4.5 and 6.",
                        GUIDE)
                .of(new ContourPlot(SCAN, List.of(1.5, 3.0, 4.5, 6.0))
                        .withAxisLabels("Scan x (mm)", "Scan y (mm)")
                        .withAttributes(Attributes.NONE.id("signal-contours").name("Scan signal contours")));
    }

    private static double reading(int x, int y) {
        var signal = spot(7, (x - 7) / 5.0, (y - 10) / 4.0) + spot(5, (x - 17) / 4.0, (y - 6) / 3.0);
        return Math.round(signal * 100) / 100.0;
    }

    private static double spot(double peak, double x, double y) {
        return peak * Math.exp(-(x * x + y * y));
    }
}
