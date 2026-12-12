package dev.goldberry.plot.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.plot.axis.PlotAxis;

class ViewportTest {

    private static final double EPSILON = 1e-12;

    @Test
    void zoomKeepsThePointerOnTheSameDataCoordinates() {
        var zoom = Viewport.FIT.zoom(2, 0.3, 0.7);

        assertEquals(0.3, zoom.x() + 0.3 * zoom.span(), EPSILON);
        assertEquals(0.7, zoom.y() + 0.7 * zoom.span(), EPSILON);
        assertEquals(Viewport.FIT, zoom.zoom(0.5, 0.3, 0.7));
    }

    @Test
    void zoomAndPanClampToTheFittedRange() {
        var zoom = Viewport.FIT.zoom(1000, 0.5, 0.5);

        assertEquals(1.0 / 64, zoom.span());
        assertEquals(new Viewport(0, 1 - zoom.span(), zoom.span()), zoom.pan(-100, 100));
        assertEquals(Viewport.FIT, zoom.zoom(0.0001, 0.5, 0.5));
    }

    @Test
    void keyboardReadingCanBringAClippedSampleIntoView() {
        var zoom = Viewport.FIT.zoom(2, 0.5, 0.5);

        assertEquals(zoom, zoom.reveal(0.4, 0.6));
        assertEquals(new Viewport(0, 0.5, 0.5), zoom.reveal(0, 1));
    }

    @Test
    void histogramEdgesBelongToTheNextBinExceptAtTheOuterEdge() {
        var axis = PlotAxis.fit(0, 2).map(0, 200);
        var geometry = new Geometry(0, 0, 200, 200, axis, axis);
        var samples = List.of(
                Sample.bin(0, 1, 1, false, "[0, 1): 1", "Count 1"), Sample.bin(1, 2, 2, true, "[1, 2]: 2", "Count 2"));
        assertEquals(0, geometry.nearest(samples, axis.at(0.99), axis.at(0.5)));
        assertEquals(1, geometry.nearest(samples, axis.at(1), axis.at(0.5)));
        assertEquals(1, geometry.nearest(samples, axis.at(2), axis.at(0.5)));
    }

    @Test
    void hitTestingReadsTheVisibleEndOfAClippedSegment() {
        var axis = PlotAxis.fit(0, 20).map(0, 20);
        var geometry = new Geometry(0, 0, 20, 20, axis, axis);
        var samples = List.of(Sample.segment(-18, -9, 18, 27, "Contour"));

        assertEquals(0, geometry.nearest(samples, 1, 5));
        assertEquals(-1, geometry.nearest(samples, 1, 0));
    }
}
