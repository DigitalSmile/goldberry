package dev.goldberry.input.hit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.compositing.ClipPath;
import dev.goldberry.css.value.Affine;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.Clip;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.clip.ClipShapes;
import dev.goldberry.paint.tree.RenderTree;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.model.LogicalRect;

/// Which node is under a point.
///
/// Hit testing runs against a **snapshot taken while painting**, not against a
/// fresh layout pass. That is not an optimization — it is the only correct
/// answer. A pointer event is about what the user can see, and what they can see
/// is the last frame that was painted. Laying out again to answer would test
/// against a frame that does not exist yet, and every drag would be one frame
/// ahead of the thing it is dragging.
///
/// [#capture] records every box's rectangle while a frame is painted; [#at] and
/// [#cursorAt] read the result for the pointer router, topmost box first.
///
/// Read more: [Input and focus](https://goldberry.dev/docs/guide/input.html#how-an-event-travels).
public final class HitTest {

    private HitTest() {}

    /// One node's rectangle on screen, in logical coordinates.
    ///
    /// ## Why the *inverse* is stored and not the transform
    ///
    /// A transformed box is drawn by mapping its rectangle forward through a
    /// matrix. Asking whether a pointer is inside it is the opposite question, and
    /// the opposite question has the cleaner answer: map the **pointer** backward
    /// into the box's own coordinates and test it against the plain rectangle. The
    /// alternative — mapping the four corners forward and testing point-in-polygon
    /// — is more arithmetic, is wrong for a box that has been sheared into a
    /// non-convex screen region under nested transforms, and would be a second
    /// implementation of geometry the painter already did.
    ///
    /// So the inverse is computed **once, while painting**, from the very matrix
    /// that was handed to Blend2D. Not recomputed on the input path from the same
    /// inputs by different code: two inversions that have to agree exactly is how
    /// a pointer starts landing where the ink is not, and the failure is silent —
    /// the control looks right and simply does not respond where it looks like it
    /// should.
    ///
    /// Null for an untransformed box, which is almost all of them, and the test
    /// then costs the four comparisons it always did.
    ///
    /// @param owner   what the renderer tagged the box with — an `Element` in the
    ///                widget stack, or null for a box nobody claimed
    /// @param cursor  the shape the pointer takes over this rectangle,
    ///                recorded here rather than looked up later because the style
    ///                that decided it is gone by the next frame
    /// @param inverse undoes the transform this box was painted with, or null if
    ///                it was painted where it was laid out
    /// @param clip    what an `overflow` above this box confines it to, in the
    ///                frame's coordinates, or [Clip#NONE] when nothing does
    /// @param content the rectangle **inside the padding** — where a `canvas`
    ///                painter's own origin is, and where its input has to land.
    ///                The same as the box's own rectangle for a box with no
    ///                padding, which is most of them
    /// @param shape   what a `clip-path` keeps of the box, asked in the
    ///                coordinates it was laid out in; null when it keeps all of
    ///                it, which is nearly every box
    public record Region(
            @Nullable Object owner,
            Cursor cursor,
            float left,
            float top,
            float width,
            float height,
            @Nullable Affine inverse,
            Clip clip,
            LogicalRect content,
            @Nullable Shape shape) {

        /// Written out so that the parameters taking null for a default can say so.
        public Region(
                @Nullable Object owner,
                Cursor cursor,
                float left,
                float top,
                float width,
                float height,
                @Nullable Affine inverse,
                Clip clip,
                @Nullable LogicalRect content,
                @Nullable Shape shape) {
            Objects.requireNonNull(cursor, "cursor");
            Objects.requireNonNull(clip, "clip");
            content = content == null ? LogicalRect.of(left, top, width, height) : content;
            this.owner = owner;
            this.cursor = cursor;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.inverse = inverse;
            this.clip = clip;
            this.content = content;
            this.shape = shape;
        }

        /// A region kept whole.
        public Region(
                @Nullable Object owner,
                Cursor cursor,
                float left,
                float top,
                float width,
                float height,
                @Nullable Affine inverse,
                Clip clip,
                @Nullable LogicalRect content) {
            this(owner, cursor, left, top, width, height, inverse, clip, content, null);
        }

        /// A region whose content box is its whole rectangle.
        public Region(
                Object owner,
                Cursor cursor,
                float left,
                float top,
                float width,
                float height,
                @Nullable Affine inverse,
                Clip clip) {
            this(owner, cursor, left, top, width, height, inverse, clip, LogicalRect.of(left, top, width, height));
        }

        /// A rectangle nothing clips.
        public Region(
                Object owner,
                Cursor cursor,
                float left,
                float top,
                float width,
                float height,
                @Nullable Affine inverse) {
            this(owner, cursor, left, top, width, height, inverse, Clip.NONE);
        }

        /// An untransformed rectangle.
        public Region(Object owner, Cursor cursor, float left, float top, float width, float height) {
            this(owner, cursor, left, top, width, height, null, Clip.NONE);
        }

        /// A rectangle that asks for no particular cursor — which is most of
        /// them.
        public static Region of(Object owner, float left, float top, float width, float height) {
            return new Region(owner, Cursor.DEFAULT, left, top, width, height, null);
        }

        /// Where this box was **painted**, which is not where it was laid out
        /// when something above it was transformed.
        ///
        /// [#bounds()] is the layout rectangle. Anything reasoning about what the
        /// user can *see* wants this one instead: a row inside a scrolled list is
        /// laid out where it always was and drawn a long way from there.
        ///
        /// **A popup anchors to this one too**: a menu belongs under where its
        /// button was drawn, and the flow rectangle only agrees with that until
        /// something scrolls.
        ///
        /// A region stores the **inverse** of its matrix, because undoing a
        /// transform is what hit testing needs and inverting once while painting
        /// is what stops two inversions disagreeing. The four corners of the
        /// transformed box give its bounds for popup placement and visibility.
        public LogicalRect painted() {
            if (inverse == null) {
                return bounds();
            }
            var forward = inverse.invert();
            if (forward == null) {
                return bounds();
            }
            var painted = Clip.of(left, top, width, height).map(forward);
            return LogicalRect.of(
                    (float) painted.left(), (float) painted.top(), (float) painted.width(), (float) painted.height());
        }

        /// Whether **any** of this box survived the clip above it.
        ///
        /// [#contains] asks this of one point; this asks it of the rectangle, and
        /// it is the question a popup has to keep asking about the anchor it is
        /// following. A row scrolled past the top of its viewport is still laid
        /// out where it always was and still reported here — the walk only stops
        /// at a subtree whose *own* clip went empty, and a row is not one — so a
        /// menu hanging off it would go on pointing at a widget nobody can see.
        ///
        /// **The clip, and not the window.** [Clip#NONE] is what a box with no
        /// clipping ancestor is painted under, and it admits everything: this
        /// answers "has it left the viewport that confines it", which is what a
        /// scroll does to an anchor, and says nothing about a box that left the
        /// window by some other route. The window is the caller's to know.
        ///
        /// A box of no area stays invisible even if rotation gives its
        /// bounding rectangle an area.
        public boolean isVisible() {
            if (width == 0 || height == 0) {
                return false;
            }
            var rect = painted();
            return !clip.intersect(Clip.of(rect.left(), rect.top(), rect.width(), rect.height()))
                    .isEmpty();
        }

        /// This rectangle as a plain one, in the window's logical coordinates.
        ///
        /// The rectangle **layout** produced, without the owner, the cursor or
        /// the transform. Not what a popup anchors to: see [#painted()], which
        /// is the same rectangle for every box nothing transformed and the right
        /// one for the boxes something did.
        public LogicalRect bounds() {
            return LogicalRect.of(left, top, width, height);
        }

        /// Whether the window-coordinate point hits this region after clipping and transforms.
        public boolean contains(float x, float y) {
            // The clip first, and in the **frame's** coordinates rather than the
            // box's. A row scrolled out of its viewport is still laid out where
            // it always was -- Yoga never saw the scroll, which is a transform
            // on the content -- so its own rectangle happily contains a pointer
            // that is nowhere near it on screen. Testing the clip is what makes
            // "not visible" and "not clickable" the same thing.
            if (!clip.isNone() && !clip.contains(x, y)) {
                return false;
            }
            // Back into the coordinates the box was laid out in, where it is
            // still the axis-aligned rectangle Yoga produced.
            var localX = inverse == null ? x : inverse.mapX(x, y);
            var localY = inverse == null ? y : inverse.mapY(x, y);
            return localX >= left
                    && localX < left + width
                    && localY >= top
                    && localY < top + height
                    && (shape == null || shape.contains(localX, localY));
        }
    }

    /// What a `clip-path` keeps of a box: whether a point, in the coordinates
    /// the box was laid out in, is inside it.
    @FunctionalInterface
    public interface Shape {
        /// Whether the point is inside the shape, in the box's layout coordinates.
        boolean contains(double x, double y);
    }

    /// Lays `root` out against `frame` and records every box's rectangle.
    ///
    /// In paint order — parents before children — which is what makes
    /// [#at] able to take the last match as the topmost.
    ///
    /// A box whose transform cannot be inverted is **dropped**. That is
    /// `scale(0)` and the handful of matrices like it: they collapse the box to a
    /// line or a point, so there is nothing on screen for a pointer to be inside
    /// of, and every point in the plane would otherwise map into it.
    public static List<Region> capture(Frame frame, Box root) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(root, "root");
        var regions = new ArrayList<Region>();
        BoxPainter.forEachPlacedBox(frame, root, placed -> collect(regions, placed));
        return List.copyOf(regions);
    }

    /// The rectangles of the tree `tree` last laid out.
    ///
    /// **This is the form an application wants.** The `(Frame, Box)` overload
    /// lays the tree out again to answer, so a window using it pays for two full
    /// layout passes per frame — one to paint and one to know where it painted.
    /// A [RenderTree] has already done the pass, and both questions read the same
    /// answer.
    ///
    /// @throws IllegalStateException if the tree has never been updated
    public static List<Region> capture(RenderTree tree) {
        Objects.requireNonNull(tree, "tree");
        var regions = new ArrayList<Region>();
        tree.forEachPlacedBox(placed -> collect(regions, placed));
        return List.copyOf(regions);
    }

    private static void collect(List<Region> regions, BoxPainter.Placed placed) {
        // Hidden, or `pointer-events: none`: the pointer finds what is under
        // it. Its children are placed boxes of their own and answer for
        // themselves.
        if (!placed.box().presence().isHit()) {
            return;
        }
        var layout = placed.layout();
        Affine inverse = null;
        if (!placed.isPlain()) {
            inverse = placed.transform().invert();
            if (inverse == null) {
                return;
            }
        }
        // The content box, resolved exactly as `BoxPainter.paintCanvas` resolves
        // it -- through `Length.resolve`, which is where that arithmetic lives so
        // that the painter and this cannot drift.
        var edges = BoxEdges.content(placed.box(), layout.width(), layout.height());
        var left = (float) edges.left();
        var top = (float) edges.top();
        var right = (float) edges.right();
        var bottom = (float) edges.bottom();
        var box = placed.box();
        var clipPath = box.presence().compositing().clip();
        Shape shape = clipPath instanceof ClipPath.None
                ? null
                : (x, y) -> ClipShapes.contains(
                        clipPath, box, layout.width(), layout.height(), x - layout.left(), y - layout.top());
        regions.add(new Region(
                box.owner(),
                box.cursor(),
                layout.left(),
                layout.top(),
                layout.width(),
                layout.height(),
                inverse,
                placed.clip(),
                LogicalRect.of(
                        layout.left() + left,
                        layout.top() + top,
                        Math.max(0, layout.width() - left - right),
                        Math.max(0, layout.height() - top - bottom)),
                shape));
        var text = box.text();
        if (text == null || text.ranges() == null) {
            return;
        }
        var content = regions.getLast().content();
        var ranges = text.ranges();
        var placedRanges = ranges.place(text.paragraph(), text.flow(), content.width());
        for (var index = 0; index < placedRanges.size(); index++) {
            var range = ranges.ranges().get(index);
            if (range.owner() == null) {
                continue;
            }
            for (var piece : placedRanges.get(index)) {
                var bounds = piece.bounds().offsetBy(content.left(), content.top());
                regions.add(new Region(
                        range.owner(),
                        range.cursor(),
                        bounds.left(),
                        bounds.top(),
                        bounds.width(),
                        bounds.height(),
                        inverse,
                        placed.clip(),
                        bounds,
                        shape));
            }
        }
    }

    /// The topmost node containing `(x, y)`, in logical coordinates.
    ///
    /// Scanned backwards, because [#capture] records parents before children and
    /// the later a box was painted the more of it the user can see. A box with no
    /// owner is skipped rather than returned: it is scenery, and a pointer event
    /// delivered to it would have nowhere to go.
    public static Optional<Object> at(List<Region> regions, float x, float y) {
        Objects.requireNonNull(regions, "regions");
        for (var i = regions.size() - 1; i >= 0; i--) {
            var region = regions.get(i);
            if (region.owner() != null && region.contains(x, y)) {
                return Optional.of(region.owner());
            }
        }
        return Optional.empty();
    }

    /// The shape the pointer should take at `(x, y)`.
    ///
    /// Scanned backwards like [#at], and the first rectangle that asks for
    /// something other than [Cursor#DEFAULT] wins — so a `cursor: pointer` on a
    /// button applies to the label inside it without the label having to repeat
    /// it. That is inheritance in the sense a user means it, arrived at by
    /// walking the stack of rectangles rather than the element tree, which is the
    /// only structure input has at this point.
    ///
    /// A box with no owner still counts. Scenery is not clickable, but it is
    /// visible, and a decorative overlay that says `cursor: wait` means it.
    public static Cursor cursorAt(List<Region> regions, float x, float y) {
        Objects.requireNonNull(regions, "regions");
        for (var i = regions.size() - 1; i >= 0; i--) {
            var region = regions.get(i);
            if (region.cursor() != Cursor.DEFAULT && region.contains(x, y)) {
                return region.cursor();
            }
        }
        return Cursor.DEFAULT;
    }

    /// The shape `owner`'s own box asks for, or null when no box of it was
    /// painted.
    ///
    /// The topmost rectangle `owner` owns, scanned backwards like [#at]; its
    /// shape is answered whatever it is, [Cursor#DEFAULT] included, because the
    /// question is what this box says and not what the pointer would show over
    /// it. What a drag follows: the box holding the pointer changing its own
    /// `cursor` mid-gesture, a grab that becomes a grabbing hand.
    public static @Nullable Cursor cursorOf(List<Region> regions, Object owner) {
        Objects.requireNonNull(regions, "regions");
        Objects.requireNonNull(owner, "owner");
        for (var i = regions.size() - 1; i >= 0; i--) {
            var region = regions.get(i);
            if (region.owner() == owner) {
                return region.cursor();
            }
        }
        return null;
    }
}
