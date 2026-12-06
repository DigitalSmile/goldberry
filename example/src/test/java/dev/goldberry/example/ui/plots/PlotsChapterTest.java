package dev.goldberry.example.ui.plots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.example.ShowcaseScene;
import dev.goldberry.example.docs.CardShape;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.plot.boxplot.BoxPlot;
import dev.goldberry.plot.contour.ContourPlot;
import dev.goldberry.plot.heatmap.HeatmapPlot;
import dev.goldberry.plot.histogram.HistogramPlot;
import dev.goldberry.plot.scatter.ScatterPlot;
import dev.goldberry.plot.scatter.ScatterPoint;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.panel.card.Card;

class PlotsChapterTest {

    @BeforeEach
    void renderer() {
        RendererRequirement.enforce();
    }

    @Test
    void mountsAllFivePlotSamplesAndTheirGuideLinks() {
        try (var scene = new ShowcaseScene();
                var session = open(scene)) {
            assertTrue(session.byId("screen-plots").isPresent());
            sample(session, "scientific-scatter-card", ScatterPlot.class);
            var histogram = sample(session, "histogram-card", HistogramPlot.class);
            var box = sample(session, "box-plot-card", BoxPlot.class);
            var heatmap = sample(session, "heatmap-card", HeatmapPlot.class);
            var contour = sample(session, "contour-card", ContourPlot.class);
            assertEquals(5, session.byRole(Role.FIGURE).size());
            assertEquals(
                    box.series().stream()
                            .flatMap(series -> series.values().stream())
                            .toList(),
                    histogram.values());
            assertEquals(heatmap.grid(), contour.grid());
        }
    }

    @Test
    void scatterMarkupPreservesIndependentCoordinates() {
        try (var scene = new ShowcaseScene();
                var session = open(scene)) {
            var plot = sample(session, "scientific-scatter-card", ScatterPlot.class);
            assertEquals("thermistor-plot", plot.attributes().id());
            assertEquals("Temperature (°C)", plot.xLabel());
            assertEquals("Resistance (kΩ)", plot.yLabel());
            assertEquals(8, plot.points().size());
            assertEquals(new ScatterPoint(14.5, 16.3), plot.points().get(1));
            assertEquals(new ScatterPoint(20, 12.5), plot.points().get(2));
            assertEquals(new ScatterPoint(20, 13.6), plot.points().get(3));
        }
    }

    private static Session open(ShowcaseScene scene) {
        return Offscreen.of(1360, 1400)
                .stylesheets(scene.stylesheets(Theme.NORD_DARK))
                .session(scene.root("plots"));
    }

    private static <T extends Widget> T sample(Session session, String cardId, Class<T> type) {
        var card =
                assertInstanceOf(Card.class, session.byId(cardId).orElseThrow().widget());
        assertEquals(Optional.of(PlotsChapter.GUIDE), CardShape.link(card), cardId);
        assertEquals(List.of(), CardShape.problems(card), cardId);
        return card.children().stream()
                .filter(type::isInstance)
                .map(type::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + type.getSimpleName() + " in #" + cardId));
    }
}
