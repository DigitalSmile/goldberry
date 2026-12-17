package dev.goldberry.frame;

import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;

/// The window units per logical pixel along each axis of a frame.
/// Window units can be device pixels on Windows or points on a Retina display.
/// Keep both ratios in double precision until the final position is known.
public record FrameCoordinates(LogicalSize units, double x, double y) {

    /// An empty window or buffer has no ratio to apply.
    public static FrameCoordinates of(LogicalSize units, PhysicalSize pixels, DisplayScale scale) {
        if (units.isEmpty() || pixels.isEmpty()) {
            return new FrameCoordinates(units, 1, 1);
        }
        return new FrameCoordinates(
                units,
                (double) units.width() * scale.factor() / pixels.width(),
                (double) units.height() * scale.factor() / pixels.height());
    }

    /// A pointer position in the coordinates of the frame being hit-tested.
    public LogicalPoint logical(float windowX, float windowY) {
        return new LogicalPoint((float) (windowX / x), (float) (windowY / y));
    }

    /// A window-relative work area in the same coordinates as a popup's anchor.
    public LogicalRect logical(LogicalRect bounds) {
        return LogicalRect.of(
                (float) (bounds.left() / x), (float) (bounds.top() / y), (float) (bounds.width() / x), (float)
                        (bounds.height() / y));
    }

    /// A horizontal offset or width in whole window units.
    public int windowX(float logical) {
        return Math.toIntExact(Math.round(logical * x));
    }

    /// A vertical offset or height in whole window units.
    public int windowY(float logical) {
        return Math.toIntExact(Math.round(logical * y));
    }
}
