package dev.goldberry.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;

class FrameCoordinatesTest {

    @ParameterizedTest
    @CsvSource({"875, 568, 700, 454.4", "108, 495, 86.4, 396", "125, 404, 100, 323.2", "-10, 995, -8, 796"})
    @DisplayName("at 125% a Windows pointer reaches the painted point, including during a drag outside")
    void windowsPointer(float x, float y, float expectedX, float expectedY) {
        var point = FrameCoordinates.of(LogicalSize.of(2560, 990), PhysicalSize.of(2560, 990), new DisplayScale(1.25f))
                .logical(x, y);
        assertEquals(LogicalPoint.of(expectedX, expectedY), point);
    }

    @Test
    @DisplayName("a 125% popup anchor and its work area are in the same frame as the pointer")
    void scaledPopup() {
        var coordinates =
                FrameCoordinates.of(LogicalSize.of(1920, 976), PhysicalSize.of(1920, 976), new DisplayScale(1.25f));
        assertEquals(1325, coordinates.windowX(1060));
        assertEquals(139, coordinates.windowY(111.2f));
        assertEquals(LogicalRect.of(-80, -40, 1536, 800), coordinates.logical(LogicalRect.of(-100, -50, 1920, 1000)));
    }

    @Test
    @DisplayName("resizing keeps a pixel on the same side of a shared control edge")
    void exactBoundary() {
        var point = FrameCoordinates.of(LogicalSize.of(702, 703), PhysicalSize.of(702, 703), new DisplayScale(1.25f))
                .logical(75, 75);
        assertEquals(LogicalPoint.of(60, 60), point);
    }

    @ParameterizedTest
    @CsvSource({"800, 600, 1", "1000, 750, 1.25", "1600, 1200, 2"})
    @DisplayName("an SDL window already in logical units keeps fractional pointer positions")
    void pointerAlreadyInPoints(int width, int height, float scale) {
        var coordinates =
                FrameCoordinates.of(LogicalSize.of(800, 600), PhysicalSize.of(width, height), new DisplayScale(scale));
        assertEquals(LogicalPoint.of(71.5f, 80.25f), coordinates.logical(71.5f, 80.25f));
        assertEquals(72, coordinates.windowX(71.5f));
        assertEquals(80, coordinates.windowY(80.25f));
    }

    @Test
    @DisplayName("each axis reaches the frame edge when the backing store rounds to whole pixels")
    void fractionalFrameEdge() {
        var pixels = PhysicalSize.of(1001, 753);
        var scale = new DisplayScale(1.25f);
        var point = FrameCoordinates.of(LogicalSize.of(801, 602), pixels, scale).logical(801, 602);
        assertEquals(scale.toLogical(pixels.width()), point.x());
        assertEquals(scale.toLogical(pixels.height()), point.y());
    }

    @Test
    @DisplayName("an empty window or buffer preserves the reported pointer coordinates")
    void noDrawableExtent() {
        var point = LogicalPoint.of(12, 34);
        var scale = new DisplayScale(1.5f);
        assertEquals(
                point,
                FrameCoordinates.of(LogicalSize.of(0, 600), PhysicalSize.of(800, 600), scale)
                        .logical(12, 34));
        assertEquals(
                point,
                FrameCoordinates.of(LogicalSize.of(800, 600), PhysicalSize.of(0, 0), scale)
                        .logical(12, 34));
    }
}
