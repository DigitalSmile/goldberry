package dev.goldberry.paint.overflow;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.render.model.LogicalRect;

/// A box that did not fit the box it was laid out in.
///
/// Not an error and not a paint decision: overflow is CSS's behaviour, and a
/// window narrower than its content is *supposed* to overflow rather than
/// deform. What this records is that it happened and where, because a control
/// pushed off the edge of a window looks exactly like a control that was never
/// built.
///
/// [OverflowLog] says it once; [#between] is what the render tree asks after
/// every layout.
///
/// Read more: [How layout works](https://goldberry.dev/docs/layout/index.html#the-box-model).
///
/// @param container what the child was laid out in — a type name, an id, or
///                  `"a box"` for a node the widget layer did not name
/// @param child     the same for the box that overran it
/// @param overrunX  the larger distance past the left or right edge, in logical
///                  pixels, or 0 when the child fits horizontally
/// @param overrunY  the same for the top and bottom edges
public record Overrun(String container, String child, float overrunX, float overrunY) {

    public Overrun {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(child, "child");
    }

    /// The overrun of `child` inside `parent`, or null when it fits.
    ///
    /// Both rectangles are in the **parent's** coordinates, which is what Yoga
    /// reports. Centring an oversized child can push it past both edges.
    ///
    /// **A container with no size.** A `0 × 0` box is an anchor that placed
    /// children hang off, not a box anything could fit inside — every child
    /// overruns it by its own whole size. A slider's ticks are the case: they sit
    /// around a zero-width mark.
    ///
    /// **A pixel or two.** Layout is rounded onto the device pixel grid and a
    /// line box may be shorter than the face's natural leading — CSS allows
    /// `line-height` tighter than the text in it, and text that overhangs its
    /// line box is the normal consequence.
    public static @Nullable Overrun between(String container, String child, LogicalRect parent, LogicalRect box) {
        if (parent.size().width() <= 0 || parent.size().height() <= 0) {
            return null;
        }
        var x = Math.max(-box.left(), box.right() - parent.size().width());
        var y = Math.max(-box.top(), box.bottom() - parent.size().height());
        if (x <= TOLERANCE && y <= TOLERANCE) {
            return null;
        }
        return new Overrun(container, child, Math.max(0, x), Math.max(0, y));
    }

    /// How far past an edge is still "fits", in logical pixels.
    private static final float TOLERANCE = 2.0f;

    /// One line, naming both boxes and the distance.
    @Override
    public String toString() {
        var axes = overrunX > 0 && overrunY > 0
                ? overrunX + " wide and " + overrunY + " tall"
                : overrunX > 0 ? overrunX + " wide" : overrunY + " tall";
        return child + " overruns " + container + " by " + axes;
    }
}
