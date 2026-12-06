package dev.goldberry.plot.contour;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.kdl.KdlParser;
import dev.goldberry.plot.contour.MarchingSquares.Point;
import dev.goldberry.plot.contour.MarchingSquares.Segment;
import dev.goldberry.plot.grid.NumericGrid;
import dev.goldberry.plot.view.Mark.Line;
import dev.goldberry.plot.view.PlotView.ColorScale;
import dev.goldberry.plot.view.Sample;
import dev.goldberry.widgets.Widgets;

class ContourPlotTest {

    @Test
    void exposesTheInterpolatedLineAndMakesItsWholeStrokeReadable() {
        var grid = new NumericGrid(100, 20, 2, 4, List.of(List.of(0.0, 2.0), List.of(0.0, 2.0)));
        var view = new ContourPlot(grid, List.of(.5)).view();

        assertEquals(List.of(new Line(100.5, 20, 100.5, 24, .25)), view.data().marks());
        assertEquals(
                List.of(Sample.segment(100.5, 20, 100.5, 24, "Level 0.5")),
                view.data().samples());
        assertEquals(new ColorScale(0, 2), view.colorScale());
        assertEquals(
                List.of(new Line(101, 20, 101, 24, .5)),
                new ContourPlot(grid, List.of()).view().data().marks());
    }

    @Test
    void pairsTheCorrectEdgesOnEitherSideOfTheBilinearSaddle() {
        var towardPositive = MarchingSquares.segments(field(2, -1, 2, -1), 0);
        assertEquals(2, towardPositive.size());
        assertSegment(towardPositive.getFirst(), 2.0 / 3, 0, 1, 1.0 / 3);
        assertSegment(towardPositive.getLast(), 0, 2.0 / 3, 1.0 / 3, 1);

        var towardNegative = MarchingSquares.segments(field(1, -2, 1, -2), 0);
        assertEquals(2, towardNegative.size());
        assertSegment(towardNegative.getFirst(), 0, 1.0 / 3, 1.0 / 3, 0);
        assertSegment(towardNegative.getLast(), 2.0 / 3, 1, 1, 2.0 / 3);

        var close = MarchingSquares.segments(field(6, -2.6, 2.1, -5.468), -.1);
        assertEquals(2, close.size());
        assertEquals(0, close.getFirst().start().y());
        assertEquals(1, close.getFirst().end().x());
    }

    @Test
    void crossesAtAnExactSaddleAndDeduplicatesEdgesOnTheLevel() {
        var huge = Double.MAX_VALUE;
        assertEquals(
                List.of(
                        new Segment(new Point(.5, 0), new Point(.5, 1)),
                        new Segment(new Point(0, .5), new Point(1, .5))),
                MarchingSquares.segments(field(huge, -huge, huge, -huge), 0));
        var ridge = new NumericGrid(0, 0, 1, 1, List.of(List.of(0.0, 0.0), List.of(1.0, 1.0), List.of(0.0, 0.0)));
        assertEquals(List.of(new Segment(new Point(0, 1), new Point(1, 1))), MarchingSquares.segments(ridge, 1));
        assertEquals(
                List.of(),
                new ContourPlot(field(1, 1, 1, 1), List.of()).view().data().marks());
    }

    @Test
    void inflatesFiniteLevelsAndRequiresAtLeastOneFullCell() {
        var nodes = KdlParser.parse("""
                contour-plot 1.5 2.5 x-step=2 y-min=4 y-label="Depth" {
                    grid-row 0 1 2
                    grid-row 1 2 3
                }
                contour-plot 2 "high"
                contour-plot 2 2
                contour-plot { grid-row 0 1; }
                """);
        var inflater = Widgets.inflater();
        var contour = assertInstanceOf(ContourPlot.class, inflater.inflate(nodes.getFirst()));
        assertEquals(List.of(1.5, 2.5), contour.levels());
        assertEquals(
                new NumericGrid(0, 4, 2, 1, List.of(List.of(0.0, 1.0, 2.0), List.of(1.0, 2.0, 3.0))), contour.grid());
        assertEquals("Depth", contour.yLabel());
        for (var node : nodes.subList(1, nodes.size())) {
            assertThrows(IllegalArgumentException.class, () -> inflater.inflate(node));
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> new ContourPlot(field(0, 0, 1, 1), List.of(Double.POSITIVE_INFINITY)));
    }

    private static NumericGrid field(double bottomLeft, double bottomRight, double topRight, double topLeft) {
        return new NumericGrid(0, 0, 1, 1, List.of(List.of(bottomLeft, bottomRight), List.of(topLeft, topRight)));
    }

    private static void assertSegment(Segment segment, double x1, double y1, double x2, double y2) {
        assertEquals(x1, segment.start().x(), 1e-12);
        assertEquals(y1, segment.start().y(), 1e-12);
        assertEquals(x2, segment.end().x(), 1e-12);
        assertEquals(y2, segment.end().y(), 1e-12);
    }
}
