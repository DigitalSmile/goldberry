package dev.goldberry.paint.tree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.value.Affine;
import dev.goldberry.css.value.TransformBox;
import dev.goldberry.layout.Overflow;
import dev.goldberry.motion.layout.LayoutTracks;
import dev.goldberry.natives.yoga.YogaConfig;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.Clip;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Layer;
import dev.goldberry.paint.Path;
import dev.goldberry.paint.clip.ClipShapes;
import dev.goldberry.paint.cull.BoxInk;
import dev.goldberry.paint.overflow.Overrun;
import dev.goldberry.paint.tree.geometry.DamageMerge;
import dev.goldberry.paint.tree.geometry.RoundedClip;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.render.model.PhysicalSize;

/// The retained render tree — the third of the toolkit's three trees, kept
/// between frames.
///
/// Hold one per window for the life of the window, hand it each frame's [Box]
/// tree, and paint it:
///
/// ```java
/// try (var render = RenderTree.create()) {
///     window.onPaint(frame -> {
///         render.update(frame, renderer.render(tree));
///         render.paint(frame);
///     });
/// }
/// ```
///
/// ## What it is for
///
/// A Yoga tree that is built, read and freed every frame — which is what
/// [BoxPainter#paint] does for a one-shot picture — throws two things away:
///
/// - **The measure callbacks.** An upcall stub is a confined `Arena` and a
///   `MethodHandle` bound into native code — 11 µs each, against 0.3 µs to call
///   through one, paid per text node per frame.
/// - **Yoga's layout cache.** A tree that is freed has no cache; and a tree that
///   is kept but has every style re-set on it every frame has one that never
///   hits, because Yoga dirties a node when a style is *set*, not when it
///   changes. [RenderObject#apply] guards every setter for exactly that reason.
///
/// ## What it deliberately is not
///
/// It is **not** something a widget touches. Widgets describe themselves as
/// immutable boxes and this tree is reconciled against that description, so the
/// declarative contract is untouched and this layer could be deleted without
/// changing a single widget — the toolkit would simply be slower. That is also
/// what makes it testable: the same box tree through either path must produce the
/// same pixels, and a golden image says so.
///
/// Confined to the UI thread and must be closed: it owns Yoga nodes and the
/// native memory behind their measure callbacks.
///
/// Read more: [Architecture](https://goldberry.dev/docs/overview/architecture.html#the-three-trees).
public final class RenderTree implements AutoCloseable {

    private final YogaConfig config = YogaConfig.create();

    /// The boxes Yoga lays out one line short, collected by each reconcile and
    /// pinned after the layout pass that follows it.
    private final ShrinkToFit shrink = new ShrinkToFit();

    /// Layout animation: where each named box was, and its move.
    private final LayoutMotion motion = new LayoutMotion();
    private final Thread owner = Thread.currentThread();

    private @Nullable RenderObject root;

    /// The scale the config is currently set to.
    ///
    /// Yoga rounds computed positions onto a pixel grid and the grid is the
    /// config's, which is what makes a 1px border one crisp device pixel at any
    /// display scale. Changing it invalidates every position in the tree and
    /// Yoga has no way to be told so — a config change does not dirty a node —
    /// so a scale change rebuilds. That is a window being dragged to another
    /// monitor, not a frame.
    private float pointScale;

    private float lastWidth;
    private float lastHeight;

    private boolean closed;

    private RenderTree() {}

    /// Creates an empty render tree. Call [#close()] when its native resources are no longer
    /// needed.
    public static RenderTree create() {
        return new RenderTree();
    }

    /// Reconciles this tree against `box` and lays it out to fill `frame`.
    ///
    /// Call once per frame, before [#paint] or [#forEachPlacedBox].
    public void update(Frame frame, Box box) {
        update(frame, box, LayoutTracks.NO_CLOCK);
    }

    /// [#update(Frame, Box)] at `nowMillis` on the frame clock, which is what
    /// moves a box with a `view-transition-name` from where it was to where
    /// layout put it. Without a clock such a box is drawn straight where it is.
    ///
    /// @param nowMillis the frame's time, the renderer's clock's; or
    ///                  [LayoutTracks#NO_CLOCK]
    public void update(Frame frame, Box box, double nowMillis) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(box, "box");
        requireUsable();

        motion.beginReconcile();
        var root = reconcile(box, frame.scale().factor());

        var size = frame.size();
        // Yoga skips a subtree with nothing dirty in it, so on a static frame
        // this call is close to free — which is the whole return on the guards
        // in `RenderObject.apply`.
        layOut(root, size.width(), size.height());
        // Where Yoga put everything, and what each subtree draws -- read once,
        // here, rather than in each of the walks that follow. A frame painted
        // twice (a damage pass and a full one) settles once.
        //
        // The same walk is the overflow watch: every subtree it enters was laid
        // out again, and each one is asked whether a child ran past it. On a
        // static frame it enters nothing, and only the first overrun of each
        // shape is ever said out loud.
        root.settle();
        // After the layout it reads and before anything is painted or hit.
        // A box that moved changes the ink of every node above it, and only
        // those are measured again: the rest held their rectangles.
        if (motion.step(root, nowMillis)) {
            root.settle();
        }
    }

    /// Whether a box with a `view-transition-name` is still travelling from
    /// where it was to where layout put it, as of the last [#update]: a frame
    /// loop that stops asking for frames while one is would leave it stopped
    /// halfway.
    public boolean isMoving() {
        return motion.isMoving();
    }

    /// Every box in the tree laid out past the box it is in, as of the last
    /// layout.
    ///
    /// **The deterministic question**, for a test. The log says each shape of
    /// overrun once per process, so asserting that `OverflowLog.reported()` is
    /// empty depends on what every earlier test said. This walks the whole tree,
    /// whatever was laid out this pass, and logs nothing.
    ///
    /// The same exemptions as the log: a box that clips on purpose, a child
    /// placed by insets, and a pixel or two.
    ///
    /// Read more: [Overruns](https://goldberry.dev/docs/guide/testing.html#overruns).
    ///
    /// @return the overruns in tree order; empty before the first layout
    public List<Overrun> overruns() {
        requireUsable();
        var current = root;
        if (current == null) {
            return List.of();
        }
        var found = new ArrayList<Overrun>();
        OverflowWatch.walk(current, found::add);
        return List.copyOf(found);
    }

    /// Runs Yoga over the tree, and once more when [ShrinkToFit] pinned a box
    /// that the first pass laid out at its cap.
    ///
    /// The second pass re-lays out only what the pins dirtied, and there is no
    /// third: a pinned box has a definite width, which is a case Yoga gets
    /// right.
    private void layOut(RenderObject root, float width, float height) {
        if (root.containsPercentagePadding()
                && (Float.compare(width, lastWidth) != 0
                        || Float.compare(height, lastHeight) != 0
                        || root.node().isDirty())) {
            root.refreshPadding();
        }
        lastWidth = width;
        lastHeight = height;
        root.node().calculateLayout(width, height);
        if (shrink.pin()) {
            root.refreshPadding();
            root.node().calculateLayout(width, height);
        }
    }

    /// Brings the retained tree in line with `box`, at `scale`. The half of
    /// [#update] that is not the layout pass, shared with [#measure].
    private RenderObject reconcile(Box box, float scale) {
        if (root != null && scale != pointScale) {
            // Every computed edge in the tree was rounded to the old grid. There
            // is no call that says "re-round everything", so the tree goes.
            root.close();
            root = null;
        }
        if (root == null) {
            config.setPointScaleFactor(scale);
            pointScale = scale;
            root = new RenderObject(config, box.text() != null);
        } else if (!root.accepts(box)) {
            // The root changed kind — a text root became a container, or the
            // application swapped in an unrelated tree.
            root.close();
            root = new RenderObject(config, box.text() != null);
        }
        // No parent: the root's containing block is the window, which has no
        // padding to be placed inside of, and Yoga does not lay a root out as an
        // absolute child.
        root.update(box, null, config, shrink, motion);
        return root;
    }

    /// Lays the tree out against `available` and reports the size it wants, with
    /// no surface to paint into.
    ///
    /// **What a popup is sized by.** A menu is as tall as its items and as wide as
    /// its longest label, and neither is known until Yoga has been run — but a
    /// platform window has to be given a size *before* there is anything to paint
    /// into it. Every other layout pass in the toolkit starts from a [Frame],
    /// which is a surface that already exists.
    ///
    /// An available dimension of [Float#NaN] is Yoga's "undefined": the tree
    /// takes its content size along that axis. A number is a **bound and not a
    /// target** — the tree may come back smaller, and a paragraph wraps at it
    /// rather than overflowing. Passing undefined for the width of a tree with
    /// text in it therefore measures it as one unwrapped line, which is right for
    /// a menu item and wrong for a paragraph, and is the caller's choice to make.
    ///
    /// Two floats rather than a [LogicalSize], for exactly that reason: a size is
    /// a size, and refuses `NaN`. "Undefined" is not a size and this is the one
    /// place the toolkit needs to say it.
    ///
    /// A **definite** dimension will be filled by a root that grows, because
    /// `flex-grow` on a root with a definite main size is growth into it. So a
    /// caller measuring something that fills its window must leave the axis it
    /// fills undefined, or it measures the window rather than the content.
    ///
    /// This is a **real layout pass** and leaves the tree laid out at that size,
    /// so the [#update] that follows re-lays it out at the size the surface turned
    /// out to be. Yoga skips what has not changed, so the second pass is cheap
    /// rather than free.
    ///
    /// @param box       the tree to measure
    /// @param scale     the display scale to round edges against — the same one
    ///                  the eventual frame will use, or the measurement is against
    ///                  a different pixel grid than the paint
    /// @param availableWidth  the width to lay out in, or `NaN` for content size
    /// @param availableHeight the height to lay out in, or `NaN`
    /// @return the size the root came out as, in logical pixels
    public LogicalSize measure(Box box, DisplayScale scale, float availableWidth, float availableHeight) {
        Objects.requireNonNull(box, "box");
        Objects.requireNonNull(scale, "scale");
        requireUsable();

        var root = reconcile(box, scale.factor());
        layOut(root, availableWidth, availableHeight);
        root.settle();
        var layout = root.layout();
        return new LogicalSize(layout.width(), layout.height());
    }

    /// Paints the tree, but **only inside `damage`**.
    ///
    /// The other half of damage tracking: `damage(frame)` says which region
    /// changed, and this rasterizes only that region instead of the whole frame.
    /// On a window where one control is hovering, that is the difference between
    /// repainting 960×640 and repainting 80×32.
    ///
    /// **Only correct where the buffer kept last frame's pixels**, which is a
    /// promise the backend makes and this class cannot check — ask
    /// [dev.goldberry.Window#canRepaintPartially()] and fall
    /// back to [#paint(Frame)] when it says no.
    ///
    /// An **empty** list means nothing changed and nothing is drawn at all, which
    /// is the same meaning it has for `present` and is the best case rather than
    /// a degenerate one: a window sitting still costs no rasterization.
    ///
    /// Several rectangles are clipped to **one** — their union. Blend2D's clip is
    /// a rectangle, so honouring them separately would mean one full pass per
    /// rectangle, and the tree walk is what a pass costs. `damage` already merges
    /// overlapping regions and gives up past a handful, so the union is close to
    /// the rectangles themselves in every case that reaches here.
    public void paint(Frame frame, java.util.List<DamageRect> damage) {
        paint(frame, damage, false, 0);
    }

    /// [#paint(Frame, List)], with the region **replaced by `background`** before
    /// anything is drawn into it.
    ///
    /// For a buffer this tree painted last time and nobody else has touched, whose
    /// tree may be transparent: a window's root paints an opaque background over
    /// the damage, and a tree with nothing under it would blend its antialiased
    /// edges onto last frame's pixels instead. The region cleared is exactly the
    /// one painted, so no pixel outside it changes.
    ///
    /// @param background a colour as `0xAARRGGBB`, not premultiplied; 0 clears
    ///                   to transparent
    public void repaint(Frame frame, List<DamageRect> damage, int background) {
        paint(frame, damage, true, background);
    }

    private void paint(Frame frame, List<DamageRect> damage, boolean clear, int background) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(damage, "damage");
        if (damage.isEmpty()) {
            layersRepainted = 0;
            layersComposited = 0;
            boxesPainted = 0;
            boxesCulled = 0;
            return;
        }
        var bounds = damage.getFirst();
        for (var rect : damage) {
            bounds = union(bounds, rect);
        }
        var scale = frame.scale().factor();
        // Outward to whole logical pixels, because the clip is stated in logical
        // coordinates and a fractional edge would exclude the outermost row of
        // antialiasing inside the region that changed.
        var clip = Clip.of(
                Math.floor(bounds.x() / scale),
                Math.floor(bounds.y() / scale),
                Math.ceil(bounds.width() / scale) + 1,
                Math.ceil(bounds.height() / scale) + 1);
        // The damage is the *base* of the clip stack, not merely the first
        // clip: a scroll view inside the damaged region narrows it further and
        // must widen back to the damage when its subtree ends, rather than to
        // the whole frame. `repaintOnly` is what keeps it there, and what keeps
        // it out of the scissor of a GPU layer the damage cuts across, which
        // still shows whole. It puts the clip back
        // when the walk is done: the next thing drawn on this frame did not ask
        // to be clipped.
        frame.repaintOnly(clip.left(), clip.top(), clip.width(), clip.height(), () -> {
            if (clear) {
                // Inside the region, so the fill replaces only what is about to
                // be painted again.
                frame.fill(background);
            }
            paint(frame, clip);
        });
    }

    /// Paints the tree laid out by the last [#update].
    public void paint(Frame frame) {
        paint(frame, Clip.NONE);
    }

    /// The same, confined to `base` — the damage rectangle when there is one.
    private void paint(Frame frame, Clip base) {
        Objects.requireNonNull(frame, "frame");
        requireUsable();
        if (root == null) {
            throw new IllegalStateException("this render tree has never been updated, so there is nothing to paint;"
                    + " call update(frame, box) first");
        }
        // The rasterizer path is the frame's: a `BlendPath` is a native
        // allocation and an `Arena`, and `Frame` lends one to every drawing
        // call rather than each caller pooling its own.
        layersRepainted = 0;
        layersComposited = 0;
        boxesPainted = 0;
        boxesCulled = 0;
        {
            var top = root;
            var state = new Painting(
                    frame, base, (into, dx, dy) -> paint(top, dx, dy, 1.0, Affine.IDENTITY, Clip.NONE, into), null);
            // The walk's clips are the tree's own; the damage is `state`'s, and
            // is only what the walk culls against.
            paint(root, 0, 0, 1.0, Affine.IDENTITY, Clip.NONE, state);
            state.untransform();
            // Back to the clip the frame arrived with, for the reason the
            // transform goes back to identity: the next thing drawn on this
            // frame -- an application's `onPaint`, or an overlay above the
            // tree -- did not ask to be confined to the last scroll view the
            // walk happened to end inside.
            state.clipTo(Clip.NONE);
        }
    }

    /// What the frame's transform is currently set to, so a run of untransformed
    /// boxes — every box in an ordinary frame — costs no calls at all.
    private static final class Painting {

        private final Frame frame;
        private Affine current = Affine.IDENTITY;

        /// The region being repainted — the damage rectangle, or [Clip#NONE]
        /// for a full repaint. What the walk culls against, and nothing else:
        /// the frame holds it as [Frame#repaintOnly]'s region, so a reset of
        /// the clip goes back to it rather than to the whole surface, and a
        /// subtree that finished cannot widen the damage it was painted inside.
        /// Kept out of the clips below, which are the tree's own, so a GPU
        /// layer the damage cuts across is still scissored by the tree alone.
        private final Clip base;

        /// What the tree currently clips the context to, the region aside.
        /// Tracked here for the same reason `current` tracks the transform: it
        /// is context state, Blend2D offers no stack, and a run of unclipped
        /// boxes must cost no calls.
        private Clip clip = Clip.NONE;

        /// How to draw again what this painting's raster holds, shifted: what
        /// a `backdrop-filter` reads what is under its box from.
        private final Replay replay;

        /// Set on a painting a backdrop is drawn into, and null on every other.
        private final @Nullable BackdropWalk walk;

        Painting(Frame frame, Clip base, Replay replay, @Nullable BackdropWalk walk) {
            this.frame = frame;
            this.base = base;
            this.replay = replay;
            this.walk = walk;
        }

        /// Whether this is a backdrop's painting and it has reached the box
        /// the backdrop is for: nothing after that is under it.
        boolean stopped() {
            return walk != null && walk.reached;
        }

        /// What of `clip`, one of the tree's, lies in the region being
        /// repainted: what a subtree is culled against. `clip` itself for a
        /// full repaint, which allocates nothing.
        Clip visible(Clip clip) {
            return base.isNone() ? clip : clip.intersect(base);
        }

        void transform(Affine matrix) {
            if (!matrix.equals(current)) {
                frame.transform(matrix.a(), matrix.b(), matrix.c(), matrix.d(), matrix.e(), matrix.f());
                current = matrix;
            }
        }

        void untransform() {
            if (!current.isIdentity()) {
                // A painter that left the last subtree's matrix on the context
                // would hand it to whatever draws next.
                frame.resetTransform();
                current = Affine.IDENTITY;
            }
        }

        /// Confines the context to `next`, whatever it was confined to before.
        ///
        /// Two native calls rather than one, and unavoidably so: `clipTo`
        /// *intersects* with the clip in force, so narrowing and widening cannot
        /// both be expressed by it, and `resetClip` is the only way back out.
        /// The accumulated rectangle is therefore recomputed in Java and
        /// assigned whole.
        ///
        /// **The transform goes to identity first.** Blend2D applies a clip in
        /// the context's current user space, and `next` is in the frame's
        /// coordinates — a clip set while a translated subtree's matrix was in
        /// force would land at the translation twice over. The matrix the next
        /// box needs is re-assigned by [#transform] on its way through, which
        /// costs nothing it was not already paying.
        void clipTo(Clip next) {
            if (next.equals(clip)) {
                return;
            }
            untransform();
            frame.resetClip();
            if (!next.isNone()) {
                frame.clipTo(next.left(), next.top(), next.width(), next.height());
            }
            clip = next;
        }
    }

    /// Draws one node and everything under it.
    ///
    /// Recursive over the render objects rather than over a flattened list,
    /// because a promoted node interrupts the walk: its subtree is drawn into a
    /// layer of its own and the layer is composited back, so "the boxes in paint
    /// order" is no longer one sequence.
    private void paint(
            RenderObject object,
            double parentLeft,
            double parentTop,
            double parentAlpha,
            Affine parentTransform,
            Clip parentClip,
            Painting state) {

        var walk = state.walk;
        if (walk != null) {
            // Drawing what is under a `backdrop-filter`'s box: everything drawn
            // before it, and nothing from the box on.
            if (walk.reached) {
                return;
            }
            if (object == walk.target) {
                walk.reached = true;
                return;
            }
        }

        var box = object.appliedBox();
        var layout = object.layout();
        var left = parentLeft + layout.left();
        var top = parentTop + layout.top();
        var transform = compose(parentTransform, object, left, top);

        // **Nothing under here can land inside the clip**, so none of it is
        // drawn and none of it is walked. The test is against the
        // subtree's ink rather than this box's rectangle, because a child may be
        // drawn outside its parent -- and it is skipped outright when nothing
        // clips, which is every box in a window with no viewport in it and the
        // case that must stay free.
        var visible = state.visible(parentClip);
        if (!visible.isNone()
                && !object.ink().shiftedBy(left, top).mappedBy(transform).overlaps(visible)) {
            boxesCulled++;
            return;
        }

        // Before the promoted branch, not after it. A layer is rasterized whole
        // and composited with one blit, and that blit is the only thing an
        // enclosing scroll view can confine -- so a promoted node inside a
        // viewport that had not set the clip yet would blit its whole raster
        // straight over the viewport's edge.
        state.clipTo(parentClip);

        if (object.isPromoted()) {
            compositeThroughLayer(object, left, top, parentAlpha, transform, parentClip, state);
            return;
        }

        var alpha = parentAlpha * box.opacity();
        if (box.presence().isVisible() && box.presence().compositing().hasBackdrop()) {
            paintBackdrop(object, left, top, alpha, transform, parentClip, state);
        }
        state.transform(transform);
        // `visibility: hidden` leaves the box's own drawing out and walks on:
        // a child that says `visible` is drawn, which is CSS's rule.
        if (box.presence().isVisible()) {
            boxesPainted++;
            object.paintOne(
                    state.frame,
                    box.fade(alpha),
                    LogicalRect.of((float) left, (float) top, layout.width(), layout.height()),
                    transform);
        }

        // The box itself is drawn under its *parent's* clip and the children
        // under this one's. That order is what CSS means: `overflow: hidden`
        // clips the content of a box, not the box -- so a viewport still paints
        // its own background and its own border, and only what is inside it is
        // cut off.
        var clip = clipFor(box, transform, parentClip, left, top, layout);
        if (clip.isEmpty() || state.visible(clip).isEmpty()) {
            // Scrolled entirely out of sight, or out of the damage. Nothing
            // under here can produce a pixel, so the walk stops -- which is the
            // one place a clip saves the *traversal* as well as the
            // rasterization.
            return;
        }
        paintChildren(object, left, top, alpha, transform, clip, state);
        state.clipTo(parentClip);
    }

    /// Draws a node's children under `clip` — straight onto the frame, or, for a
    /// node that clips them to its rounded corners, through a layer of their own.
    ///
    /// In [#paintOrder]: by `z-index`, document order among equals.
    private void paintChildren(
            RenderObject object, double left, double top, double alpha, Affine transform, Clip clip, Painting state) {

        var box = object.appliedBox();
        // One comparison for every box with square corners, which is nearly all
        // of them: nothing is allocated and the walk below is the one it always was.
        if (box.overflow() != Overflow.VISIBLE && !box.decoration().corners().isSquare()) {
            var rounded = RoundedClip.of(box, object.layout());
            // A backdrop's box inside: its children are drawn up to it, which
            // no raster of all of them can hold. The rectangle clips them.
            var holdsTarget = state.walk != null && holds(object, state.walk.target);
            if (rounded != null && !holdsTarget && !(state.frame.hasGpu() && object.clipHoldsGpu())) {
                if (paintRounded(object, left, top, alpha, transform, clip, rounded, state)) {
                    return;
                }
            }
        }
        paintInOrder(object, left, top, alpha, transform, clip, state);
    }

    /// The children straight onto the frame under `clip`, in paint order.
    private void paintInOrder(
            RenderObject object, double left, double top, double alpha, Affine transform, Clip clip, Painting state) {
        for (var child : paintOrder(object.children())) {
            if (state.stopped()) {
                return;
            }
            paint(child, left, top, alpha, transform, clip, state);
        }
    }

    /// Whether `target` is `object` or under it.
    private static boolean holds(RenderObject object, @Nullable RenderObject target) {
        if (target == null) {
            return false;
        }
        if (object == target) {
            return true;
        }
        for (var child : object.children()) {
            if (holds(child, target)) {
                return true;
            }
        }
        return false;
    }

    /// Draws the children of a node that clips them to its `border-radius`.
    ///
    /// The rasterizer clips to rectangles only, so the corners are taken off a
    /// raster instead: the children are drawn into a layer the size of the
    /// node's content box, the four corners its rounded padding box cuts off are
    /// cleared out of it ([Frame#cutCorners]), and the layer is composited under
    /// the same rectangular clip the children would have been drawn under — so
    /// nothing reaches outside the rectangle, and nothing the curve cuts off
    /// reaches the frame.
    ///
    /// Drawn untransformed, into the layer's own coordinates, with the node's
    /// matrix applied to the composite: [#compositeThroughLayer]'s arrangement,
    /// and for its reason. The raster is kept between frames and drawn again
    /// only when something under the node changed, so a still avatar is a blit.
    ///
    /// **A GPU layer inside keeps the rectangle.** A layer's frame has no GPU
    /// surface to place one on, so a video or a `canvas3d` drawn through the
    /// raster would show what its painter draws without a GPU. Where the frame
    /// outside has a GPU surface, a subtree that asks for a GPU layer is drawn
    /// straight onto the frame under the rectangle clip instead, as before
    /// rounded clipping existed: the layer is scissored to the clip's bounding
    /// box, and UI painted over it rounds it. The node remembers this until
    /// something under it changes ([RenderObject#clipHoldsGpu()]). On a frame with
    /// no GPU surface, the painters' own drawing is what shows either way, and it
    /// is cut to the curve.
    ///
    /// @return false when the children were not drawn here, because they place a
    ///         GPU layer the frame outside can show; the caller draws them
    ///         straight onto the frame
    private boolean paintRounded(
            RenderObject object,
            double left,
            double top,
            double alpha,
            Affine transform,
            Clip clip,
            RoundedClip rounded,
            Painting state) {

        var frame = state.frame;
        var scale = frame.scale();
        var content = rounded.content();
        var l = Math.floor(left + content.left());
        var t = Math.floor(top + content.top());
        var bounds = new Bounds(
                l,
                t,
                Math.ceil(left + content.left() + content.width()) - l,
                Math.ceil(top + content.top() + content.height()) - t);
        if (!(bounds.width() > 0) || !(bounds.height() > 0)) {
            return true;
        }
        var walk = state.walk;
        Layer layer;
        if (walk == null) {
            layer = object.clipLayerFor(bounds, scale, alpha);
        } else {
            // Under a backdrop: the raster the frame has just drawn, if it is
            // the one, and otherwise one of the backdrop's own, so the node's
            // stays what the frame drew.
            var drawn = walk.cachesUsable ? object.clipLayerIfCurrent(walk.unshifted(bounds), alpha) : null;
            layer = drawn != null ? drawn : walk.scratch(bounds, scale);
        }
        if (!layer.isValid()) {
            var dx = left - bounds.left();
            var dy = top - bounds.top();
            var askedForGpu = new boolean[1];
            var inner = walk == null ? null : walk.inner();
            layer.paint(scale, into -> {
                var painting = new Painting(
                        into,
                        Clip.NONE,
                        (p, rx, ry) -> paintClippedChildren(object, dx + rx, dy + ry, alpha, content, p),
                        inner);
                paintClippedChildren(object, dx, dy, alpha, content, painting);
                painting.clipTo(Clip.NONE);
                painting.untransform();
                var outline = rounded.outline();
                into.cutCorners(
                        dx + outline.left(), dy + outline.top(), outline.width(), outline.height(), rounded.corners());
                askedForGpu[0] = into.gpuLayersAsked() > 0;
            });
            if (walk == null) {
                object.clipHoldsGpu(askedForGpu[0]);
                if (askedForGpu[0] && frame.hasGpu()) {
                    // Drawn with the GPU layers' fallbacks in it, which this frame
                    // does not need: the raster is not kept.
                    layer.valid(false);
                    return false;
                }
                layersRepainted++;
            }
        }
        if (walk == null) {
            layersComposited++;
        }
        state.clipTo(clip);
        state.transform(transform);
        frame.drawLayer(bounds.left(), bounds.top(), layer, 1.0);
        return true;
    }

    /// The children of a node that clips them to its rounded corners, into the
    /// raster they are cut from: at `(dx, dy)`, untransformed, under the node's
    /// content box.
    private void paintClippedChildren(
            RenderObject object, double dx, double dy, double alpha, RoundedClip.Area content, Painting state) {
        var inside = Clip.of(dx + content.left(), dy + content.top(), content.width(), content.height());
        for (var child : paintOrder(object.children())) {
            if (state.stopped()) {
                return;
            }
            paint(child, dx, dy, alpha, Affine.IDENTITY, inside, state);
        }
    }

    /// The clip a box's children are painted under.
    ///
    /// The parent's unchanged for the overwhelming majority of boxes, which is
    /// what keeps this free: an ordinary frame allocates nothing here and
    /// changes no context state.
    ///
    /// The rectangle is the box's **content box**: the box less its border and
    /// its padding ([BoxEdges#content]). That is narrower than CSS, which clips
    /// to the padding box and lets content show in the padding; here content
    /// scrolls under the padding and the border alike, which is what makes a
    /// viewport with a 1px edge keep that edge crisp while the rows inside it
    /// slide past, and what a text field's parts are clipped to.
    private static Clip clipFor(Box box, Affine transform, Clip parent, double left, double top, LogicalRect layout) {

        if (box.overflow() == Overflow.VISIBLE) {
            return parent;
        }
        var content = BoxEdges.content(box, layout.width(), layout.height());
        var own = Clip.of(
                left + content.left(),
                top + content.top(),
                layout.width() - content.horizontal(),
                layout.height() - content.vertical());
        return parent.intersect(own.map(transform));
    }

    /// Renders a promoted subtree into its own raster and composites it back.
    ///
    /// Three things happen here that do not happen on the ordinary path:
    ///
    /// 1. The subtree is drawn at **full strength**. Its own `opacity` is applied
    ///    once to the finished raster, which is what makes it a group.
    /// 2. It is drawn **untransformed**, into a layer whose origin is the
    ///    subtree's own bounding box. The transform is applied to the blit
    ///    instead — so a node animating a transform re-blits a raster it already
    ///    has rather than re-rasterizing itself through a new matrix.
    /// 3. The raster is **kept**. If nothing under this node changed, the layer
    ///    is still what it was and this is a blit and nothing else.
    private void compositeThroughLayer(
            RenderObject object,
            double left,
            double top,
            double parentAlpha,
            Affine transform,
            Clip parentClip,
            Painting state) {

        var frame = state.frame;
        var scale = frame.scale();
        var bounds = bounds(object, left, top);
        if (bounds == null) {
            return;
        }

        var walk = state.walk;
        Layer layer;
        if (walk == null) {
            layer = object.layerFor(bounds, scale);
            layersComposited++;
        } else {
            // Under a backdrop: the raster this frame drew for the node, if it
            // is the one, or one of the backdrop's own, so the node's is left
            // as the frame drew it.
            var drawn = walk.cachesUsable ? object.layerIfCurrent(walk.unshifted(bounds)) : null;
            layer = drawn != null ? drawn : walk.scratch(bounds, scale);
        }
        if (!layer.isValid()) {
            if (walk == null) {
                layersRepainted++;
            }
            // The subtree, drawn into the layer's own coordinates: its bounding
            // box's top-left corner becomes (0, 0), which is the one piece of
            // arithmetic a layer costs.
            var ox = left - bounds.left();
            var oy = top - bounds.top();
            var inner = walk == null ? null : walk.inner();
            layer.paint(scale, into -> {
                // [Clip#NONE] and not the clip in force outside: the layer
                // is rasterized at full extent and it is the *blit* that
                // gets confined. A clip inside this subtree still applies,
                // and lands in the layer's own coordinates for free --
                // every rectangle below is derived from the shifted origin
                // passed here.
                var painting = new Painting(
                        into,
                        Clip.NONE,
                        (p, dx, dy) -> paintIntoLayer(object, ox + dx, oy + dy, 1.0, Affine.IDENTITY, p),
                        inner);
                paintIntoLayer(object, ox, oy, 1.0, Affine.IDENTITY, painting);
                painting.clipTo(Clip.NONE);
                painting.untransform();
            });
            // Then CSS's order: the filters, the clip, and last, below, the
            // opacity and the blend the raster is composited with.
            var box = object.appliedBox();
            var compositing = box.presence().compositing();
            if (!compositing.filter().isEmpty()) {
                layer.filter(compositing.filter(), scale);
            }
            var layout = object.layout();
            var outline = ClipShapes.of(compositing.clip(), box, layout.width(), layout.height());
            if (outline != null) {
                // What is outside the outline is cleared, the box's own drawing
                // and its children's alike.
                layer.amend(
                        scale,
                        into -> into.keepInside(
                                outline.path().transformed(Affine.translate(left - bounds.left(), top - bounds.top())),
                                outline.evenOdd()));
            }
        }

        var box = object.appliedBox();
        if (box.presence().isVisible() && box.presence().compositing().hasBackdrop()) {
            // Under the group, on the raster it is composited onto: what is
            // under the box is what is under the group.
            paintBackdrop(object, left, top, parentAlpha * box.opacity(), transform, parentClip, state);
        }
        state.transform(transform);
        frame.drawLayer(
                bounds.left(),
                bounds.top(),
                layer,
                parentAlpha * box.opacity(),
                box.presence().compositing().blend());
    }

    /// Draws what is under `object`'s box again, through its `backdrop-filter`,
    /// inside its rounded border, before the box itself is drawn.
    ///
    /// **Drawn again, not read back.** The raster the box is drawn onto is
    /// redrawn from the node it started at -- the tree's root, a group's, or a
    /// rounded clip's -- up to the box and no further, into a raster of the
    /// region the filters read: the box out by their reach. What the frame
    /// holds is not read, because outside the region being repainted it holds
    /// last frame's picture, frosted already, and blurring that again would
    /// frost it twice. The rasters this frame has already drawn for groups and
    /// rounded clips under the box are blitted rather than drawn again.
    ///
    /// The result is filtered, with the raster's edge pixels repeated where the
    /// region met its edge, cut to the box's border and its radii through the
    /// box's matrix, and composited at the box's opacity.
    ///
    /// **Over a GPU layer it is the box's own background, opaque.** What the
    /// GPU draws is not in any raster here: where the frame shows GPU layers
    /// and something under the box asked for one, the frost would be of the
    /// layer's fallback, so the box is filled with its background colour at
    /// full strength instead, and its own drawing goes over that. Where the
    /// frame shows no GPU layers the fallback is what is on screen, and it is
    /// what is frosted.
    ///
    /// A frosted box drawn under another one is drawn without its own frost.
    private void paintBackdrop(
            RenderObject object,
            double left,
            double top,
            double alpha,
            Affine transform,
            Clip parentClip,
            Painting state) {

        if (state.walk != null || !(alpha > 0)) {
            return;
        }
        var box = object.appliedBox();
        var layout = object.layout();
        var frame = state.frame;
        var scale = frame.scale();
        var factor = scale.factor();
        var compositing = box.presence().compositing();
        var shape = Clip.of(left, top, layout.width(), layout.height()).map(transform);
        var region =
                BackdropRegion.of(shape, compositing.backdropReach(), frame.size(), state.visible(parentClip), factor);
        if (region == null) {
            return;
        }
        var walk = new BackdropWalk(object, -region.left(), -region.top(), true, new ArrayList<>());
        var under = Layer.of(new PhysicalSize(Math.max(1, (int) Math.ceil(region.width() * factor)), Math.max(1, (int)
                Math.ceil(region.height() * factor))));
        try {
            var askedForGpu = new boolean[1];
            try {
                under.paint(scale, into -> {
                    var painting =
                            new Painting(into, Clip.of(0, 0, region.width(), region.height()), state.replay, walk);
                    state.replay.into(painting, walk.dx, walk.dy);
                    painting.clipTo(Clip.NONE);
                    painting.untransform();
                    askedForGpu[0] = into.gpuLayersAsked() > 0;
                });
            } finally {
                // The backdrop's frame has ended, so nothing reads them any more.
                walk.scratch.forEach(Layer::close);
            }
            var outline = Path.roundRect(
                    left, top, layout.width(), layout.height(), box.decoration().corners());
            if (askedForGpu[0] && frame.hasGpu()) {
                var colour = box.background();
                if ((colour >>> 24) != 0) {
                    state.transform(transform);
                    frame.fillPath(outline, opaque(colour, alpha));
                }
                return;
            }
            var edges = region.edges();
            under.filter(compositing.backdropFilter(), scale, edges.left(), edges.top(), edges.right(), edges.bottom());
            var into = transform.then(Affine.translate(-region.left(), -region.top()));
            under.amend(scale, raster -> raster.keepInside(outline.transformed(into), false));
            state.untransform();
            frame.drawLayer(region.left(), region.top(), under, Math.min(1, alpha));
        } finally {
            under.close();
        }
    }

    /// `argb` at full strength, then faded to `alpha`.
    private static int opaque(int argb, double alpha) {
        var a = (int) Math.round(255 * Math.clamp(alpha, 0, 1));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /// How to draw a raster's content again, at `(dx, dy)` from where it was
    /// drawn, into `into`: what each painting is made with, so a
    /// `backdrop-filter` inside it can draw what is under its box.
    @FunctionalInterface
    private interface Replay {
        void into(Painting into, double dx, double dy);
    }

    /// One drawing of what is under a `backdrop-filter`'s box.
    private static final class BackdropWalk {

        /// The box, where the drawing stops; null in a raster drawn inside the
        /// backdrop, which the box is not in.
        private final @Nullable RenderObject target;

        /// How far this drawing is shifted from the raster it draws again.
        private final double dx;

        private final double dy;

        /// Whether the rasters the frame drew for groups and rounded clips can
        /// be blitted here: at the same shift from where the frame drew them.
        /// False inside a raster of the backdrop's own.
        private final boolean cachesUsable;

        /// The rasters made for this backdrop alone, closed when it is drawn.
        private final List<Layer> scratch;

        private boolean reached;

        BackdropWalk(@Nullable RenderObject target, double dx, double dy, boolean cachesUsable, List<Layer> scratch) {
            this.target = target;
            this.dx = dx;
            this.dy = dy;
            this.cachesUsable = cachesUsable;
            this.scratch = scratch;
        }

        /// `bounds` where the frame drew them, before this drawing's shift.
        Bounds unshifted(Bounds bounds) {
            return new Bounds(bounds.left() - dx, bounds.top() - dy, bounds.width(), bounds.height());
        }

        /// A raster for `bounds` that this backdrop owns and closes.
        Layer scratch(Bounds bounds, DisplayScale scale) {
            var layer = Layer.of(new PhysicalSize(
                    Math.max(1, (int) Math.ceil(bounds.width() * scale.factor())),
                    Math.max(1, (int) Math.ceil(bounds.height() * scale.factor()))));
            scratch.add(layer);
            return layer;
        }

        /// The walk for a raster drawn inside this one.
        BackdropWalk inner() {
            return new BackdropWalk(null, 0, 0, false, scratch);
        }
    }

    /// The same walk, inside a layer: the promoted node itself is drawn here
    /// rather than treated as promoted again, and its own opacity is left for the
    /// composite.
    private void paintIntoLayer(
            RenderObject object, double left, double top, double alpha, Affine transform, Painting state) {

        var box = object.appliedBox();
        var layout = object.layout();
        state.transform(transform);
        var computed = LogicalRect.of((float) left, (float) top, layout.width(), layout.height());
        if (box.presence().isVisible()) {
            boxesPainted++;
            object.paintOne(state.frame, box.fade(alpha), computed, transform);
        }

        // The promoted node's own `overflow` still clips its children, inside
        // the layer and in the layer's coordinates.
        var clip = clipFor(box, transform, Clip.NONE, left, top, computed);
        if (clip.isEmpty()) {
            return;
        }
        paintChildren(object, left, top, alpha, transform, clip, state);
    }

    /// The rectangle a promoted subtree actually covers, in logical coordinates.
    ///
    /// Not just the node's own box. Three things reach outside it and each one
    /// would be **clipped away** by a layer sized to the border box, which is a
    /// visible bug rather than a rounding difference:
    ///
    /// - a focus ring, which CSS draws outside the border box by design;
    /// - a child transformed out from under its parent;
    /// - a child that simply overflows, which flexbox allows.
    ///
    /// Rounded outward to whole logical pixels afterwards, because the layer is a
    /// raster and half a pixel of it cannot be allocated.
    ///
    /// Returns null when the subtree covers nothing, which is a zero-sized node
    /// and not an error.
    ///
    /// **Untransformed**, which is what a layer wants and only a layer: the
    /// subtree is rasterized into its own coordinates and it is the *blit* that
    /// carries the matrix. A caller measuring where a node is on screen wants
    /// [#bounds(RenderObject, double, double, Affine)] and its own accumulated
    /// transform.
    private @Nullable Bounds bounds(RenderObject object, double left, double top) {
        return bounds(object, left, top, Affine.IDENTITY);
    }

    /// The same rectangle, mapped through `transform`.
    ///
    /// @param transform this node's **own** accumulated matrix — its ancestors'
    ///                  composed with its own, which is what [#compose] returns
    ///                  for it. Passed as the root's matrix rather than composed
    ///                  again inside, because composing a box's transform needs
    ///                  the position it was written at and that has already been
    ///                  done by the caller that has it
    private @Nullable Bounds bounds(RenderObject object, double left, double top, Affine transform) {
        var box = new double[] {
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY
        };
        accumulate(object, left, top, transform, box, true);

        if (box[0] > box[2] || box[1] > box[3]) {
            return null;
        }
        // A `filter` on the node blurs or shadows everything in the layer, so
        // the layer reaches past the subtree by as far as the filter draws.
        var reach = object.appliedBox().presence().compositing().reach();
        box[0] -= reach[0];
        box[1] -= reach[1];
        box[2] += reach[2];
        box[3] += reach[3];
        var l = Math.floor(box[0]);
        var t = Math.floor(box[1]);
        return new Bounds(l, t, Math.ceil(box[2]) - l, Math.ceil(box[3]) - t);
    }

    /// Grows `into` to cover this node's painted extent and its children's.
    ///
    /// @param root whether this is the promoted node itself, whose own transform
    ///             is applied to the composite rather than inside the layer
    private static void accumulate(
            RenderObject object, double left, double top, Affine transform, double[] into, boolean root) {

        var box = object.appliedBox();
        var layout = object.layout();
        var matrix = root ? transform : compose(transform, object, left, top);

        // Outward by the ring's offset and width, which is where `outline` is
        // drawn, and by the shadow's reach, which is where `box-shadow` is --
        // the two parts of a box that are deliberately outside it.
        //
        // The ring is symmetric and the shadow is not: `0 8px 32px` reaches 24px
        // below the box and 8px above it, so taking one outset for all four
        // sides would repaint a band nothing drew in on three of them and, worse,
        // the day a shadow is offset further than it is blurred, *miss* one --
        // which leaves a smear that survives until something else repaints over
        // it.
        // One rule about what a box draws outside itself, in [BoxInk], because
        // the culler asks the same question for the opposite reason: too small a
        // rectangle here clips a focus ring off a promoted node, and too small a
        // one there drops a row that was on screen.
        var own = BoxInk.of(box, layout.width(), layout.height()).shiftedBy(left, top);
        var l = own.left();
        var t = own.top();
        var r = own.right();
        var b = own.bottom();

        // All four corners, because a rotation turns a rectangle into one that is
        // not axis-aligned and taking two corners would miss half of it.
        cover(into, matrix, l, t);
        cover(into, matrix, r, t);
        cover(into, matrix, r, b);
        cover(into, matrix, l, b);

        for (var child : object.children()) {
            var childLayout = child.layout();
            accumulate(child, left + childLayout.left(), top + childLayout.top(), matrix, into, false);
        }
    }

    private static void cover(double[] into, Affine matrix, double x, double y) {
        var mappedX = matrix.mapX(x, y);
        var mappedY = matrix.mapY(x, y);
        into[0] = Math.min(into[0], mappedX);
        into[1] = Math.min(into[1], mappedY);
        into[2] = Math.max(into[2], mappedX);
        into[3] = Math.max(into[3], mappedY);
    }

    /// A rectangle in logical coordinates, on whole-pixel boundaries.
    record Bounds(double left, double top, double width, double height) {}

    /// Hands each node its absolute position and accumulated transform.
    ///
    /// Absolute, because Yoga reports every box relative to its parent and almost
    /// nothing wants that: painting, hit testing and damage all work in the
    /// frame's own coordinates.
    ///
    /// @throws IllegalStateException if [#update] has not run
    public void forEachPlacedBox(Consumer<BoxPainter.Placed> visitor) {
        Objects.requireNonNull(visitor, "visitor");
        requireUsable();
        if (root == null) {
            throw new IllegalStateException("this render tree has never been updated, so there is no layout to walk;"
                    + " call update(frame, box) first");
        }
        visit(root, 0, 0, 1.0, Affine.IDENTITY, Clip.NONE, visitor);
    }

    /// Walks the tree, turning Yoga's parent-relative positions into absolute
    /// ones and accumulating `opacity` and `transform`.
    ///
    /// The visitor is handed a box whose colours **already include** every opacity
    /// above it, so nothing downstream has to know that `opacity` inherits its
    /// effect. The transform accumulates the same way and for the same reason —
    /// a transformed box takes its subtree with it — but cannot be folded into the
    /// box, so it travels beside it.
    ///
    /// **The positions are the untransformed ones, all the way down.** A child's
    /// place comes from Yoga, which never saw a transform; the matrix is applied
    /// to the result. That is CSS's rule, and it is what makes a hover scale cost
    /// no layout pass and move no sibling.
    private static void visit(
            RenderObject object,
            double parentLeft,
            double parentTop,
            double parentAlpha,
            Affine parentTransform,
            Clip parentClip,
            Consumer<BoxPainter.Placed> visitor) {

        var box = object.appliedBox();
        var layout = object.layout();
        var left = parentLeft + layout.left();
        var top = parentTop + layout.top();
        var alpha = parentAlpha * box.opacity();
        var transform = compose(parentTransform, object, left, top);

        var computed = LogicalRect.of((float) left, (float) top, layout.width(), layout.height());
        visitor.accept(new BoxPainter.Placed(box.fade(alpha), computed, transform, parentClip));

        // Exactly the clip the painter computes, from the same inputs in the
        // same order. Two walks that have to agree is how a pointer starts
        // landing where the ink is not -- the argument HitTest already makes
        // about the transform's inverse -- so the arithmetic is shared rather
        // than repeated.
        var clip = clipFor(box, transform, parentClip, left, top, computed);
        if (clip.isEmpty()) {
            return;
        }
        // The same two passes the painter makes, and it must be the same two: this
        // walk is what the hit test is built from, and a box drawn on top that was
        // not *clicked* first would be a header you can see and point through.
        //
        // The *unfaded* box is what the children were built from, so the
        // accumulated alpha travels as a number rather than being applied twice on
        // the way down.
        for (var child : paintOrder(object.children())) {
            visit(child, left, top, alpha, transform, clip, visitor);
        }
    }

    /// `children` in the order they are drawn and hit: by `z-index`, lowest
    /// first, and in document order among equal ones, which a stable sort
    /// keeps.
    ///
    /// The same list, unsorted and unallocated, when every child is at `auto`,
    /// which is nearly every list. The order is among siblings only: a box's
    /// children are drawn with it, so a `z-index` cannot lift a box above its
    /// parent's siblings.
    static List<RenderObject> paintOrder(List<RenderObject> children) {
        var ordered = true;
        var previous = Integer.MIN_VALUE;
        for (var child : children) {
            var z = child.appliedBox().presence().zIndex();
            if (z < previous) {
                ordered = false;
                break;
            }
            previous = z;
        }
        if (ordered) {
            return children;
        }
        var sorted = new ArrayList<>(children);
        sorted.sort(
                Comparator.comparingInt(child -> child.appliedBox().presence().zIndex()));
        return sorted;
    }

    /// A box's own transform put where the box is, then composed under its
    /// ancestors'.
    ///
    /// Returns the parent's matrix unchanged when this box has no transform,
    /// which is the path every box in an ordinary frame takes and which allocates
    /// nothing.
    static Affine compose(Affine parent, RenderObject object, double left, double top) {
        var layout = object.layout();
        return compose(parent, object.appliedBox(), left, top, layout.width(), layout.height(), object.flip());
    }

    /// [#compose(Affine, RenderObject, double, double)] for a box of `width` ×
    /// `height` at `left`, `top`, with `flip` after its own transform: the
    /// move layout animation draws it with ([LayoutMotion]), in the box's own
    /// coordinates.
    static Affine compose(Affine parent, Box box, double left, double top, double width, double height, Affine flip) {
        var own = box.transform();
        if (own.isNone() && flip.isIdentity()) {
            return parent;
        }
        Affine local;
        if (own.isNone()) {
            local = flip;
        } else {
            // `transform-box: content-box` measures inside the border and the
            // padding.
            var content = own.box() == TransformBox.CONTENT_BOX ? BoxEdges.content(box, width, height) : null;
            local = content != null
                    ? own.matrix(
                            width,
                            height,
                            (float) content.top(),
                            (float) content.right(),
                            (float) content.bottom(),
                            (float) content.left())
                    : own.matrix(width, height);
            if (!flip.isIdentity()) {
                local = local.then(flip);
            }
        }
        if (local.isIdentity()) {
            return parent;
        }
        // A transform is written in the box's own coordinates -- `translate(10px)`
        // is ten pixels right of wherever the box is, and `transform-origin:
        // 50% 50%` is the middle of *this* box. So the origin moves to (0, 0),
        // the matrix applies there, and the origin goes back.
        return Affine.translate(-left, -top)
                .then(local)
                .then(Affine.translate(left, top))
                .then(parent);
    }

    /// The regions of the frame that differ from the one before it.
    ///
    /// Call after [#update]. Every node that changed contributes the union of
    /// where it **was** and where it **is** — both, because a node that moved
    /// leaves a hole behind it, and damaging only its new position is the classic
    /// partial-repaint artefact where the old drawing stays on screen.
    ///
    /// Returns `DamageRect.all` on the first frame, and whenever the answer would
    /// be more rectangles than presenting the whole frame is worth: a hover at one
    /// corner and a caret at the other genuinely are two small regions, but past a
    /// handful the bookkeeping costs more than the upload it saves.
    ///
    /// **What this is and is not.** These rectangles say what an upload has to
    /// carry; [#paint(Frame)] still paints the frame in full. Painting less is
    /// the partial repaint's job, and that is only correct where the backend
    /// promises that the buffer it lends back holds last frame's pixels.
    public java.util.List<DamageRect> damage(Frame frame) {
        Objects.requireNonNull(frame, "frame");
        requireUsable();
        var whole = DamageRect.all(frame.pixelSize());
        if (root == null) {
            return java.util.List.of(whole);
        }

        var rects = new java.util.ArrayList<DamageRect>();
        var everything = new boolean[] {false};
        var backdrops = new ArrayList<BackdropDamage>();
        collectDamage(root, 0, 0, Affine.IDENTITY, frame, rects, everything, backdrops);
        if (!everything[0]) {
            widenForBackdrops(rects, backdrops);
        }

        if (everything[0]) {
            return java.util.List.of(whole);
        }
        // Too many to track one by one: the nearest are merged until few are
        // left, rather than the whole frame being repainted for twenty icons
        // dotted about a window. Only a frame that changed in more places than
        // are worth searching gives up.
        if (rects.size() > MAX_DAMAGE_RECTS) {
            var merged = DamageMerge.reduce(rects, MAX_DAMAGE_RECTS);
            if (merged.isEmpty()) {
                return java.util.List.of(whole);
            }
            rects = new ArrayList<>(merged.get());
        }

        // Clamped **here**, on the way out, rather than only where each rectangle
        // is computed. A node's remembered rectangle was measured against
        // whatever the frame was last time, and a window being dragged smaller
        // gives a frame that is one pixel narrower than the one before it — so
        // `union(before, now)` produces a rectangle that fits neither frame and
        // the backend rightly refuses it:
        //
        //     damage 2066x1103+0+0 falls outside the 2065x1102 px frame
        //
        // Nothing is lost by clipping: the part of `before` that is outside the
        // new frame is not on screen any more, so there is nothing there to
        // repaint.
        var clamped = new java.util.ArrayList<DamageRect>(rects.size());
        for (var rect : rects) {
            var fitted = clampTo(rect, frame.pixelSize());
            if (fitted != null) {
                clamped.add(fitted);
            }
        }
        // An empty list is a real answer and not a missing one: the SPI reads it
        // as "nothing changed, present nothing", which is exactly right for a
        // window sitting still.
        return java.util.List.copyOf(clamped);
    }

    /// `rect` cut down to `size`, or null if none of it is inside.
    private static @Nullable DamageRect clampTo(DamageRect rect, PhysicalSize size) {
        var x = Math.clamp(rect.x(), 0, size.width());
        var y = Math.clamp(rect.y(), 0, size.height());
        var right = Math.clamp(rect.x() + rect.width(), 0, size.width());
        var bottom = Math.clamp(rect.y() + rect.height(), 0, size.height());
        return right > x && bottom > y ? new DamageRect(x, y, right - x, bottom - y) : null;
    }

    /// Past this many regions, the nearest are merged ([DamageMerge]) until this
    /// many are left. Small on purpose: each rectangle is an upload of its own,
    /// and a few slightly larger ones cost less than many small ones.
    static final int MAX_DAMAGE_RECTS = 8;

    private void collectDamage(
            RenderObject object,
            double parentLeft,
            double parentTop,
            Affine parentTransform,
            Frame frame,
            java.util.List<DamageRect> into,
            boolean[] everything,
            List<BackdropDamage> backdrops) {

        var layout = object.layout();
        var left = parentLeft + layout.left();
        var top = parentTop + layout.top();
        var transform = compose(parentTransform, object, left, top);

        var compositing = object.appliedBox().presence().compositing();
        if (compositing.hasBackdrop()) {
            var shape = Clip.of(left, top, layout.width(), layout.height()).map(transform);
            var reach = compositing.backdropReach();
            backdrops.add(new BackdropDamage(
                    toPhysical(bounds(shape), frame),
                    toPhysical(
                            bounds(new Clip(
                                    shape.left() - reach[0],
                                    shape.top() - reach[1],
                                    shape.right() + reach[2],
                                    shape.bottom() + reach[3])),
                            frame)));
        }

        // **Through `transform`**, which is this node's own matrix and its
        // ancestors'. Measured with `Affine.IDENTITY` -- which is what the
        // untransformed `bounds` does -- every node under a scrolled content or a
        // transformed ancestor was damaged at its *layout* position: the rectangle
        // repainted was somewhere the node is not, so the place it actually draws
        // kept last frame's pixels and the place it does not got uploaded for
        // nothing. The children already received the composed matrix; the node
        // itself did not.
        var now = toPhysical(bounds(object, left, top, transform), frame);
        var before = object.lastRect();
        object.rememberRect(now);

        if (before == null) {
            // Never drawn: there is no "where it was", so the safe answer is that
            // the whole frame is suspect. In practice this is the first frame,
            // where it is also the true answer.
            //
            // The walk **carries on regardless**, and that is not tidiness: it is
            // what records every descendant's rectangle. Returning here instead
            // left the children with no remembered position, so the next frame
            // found them null too and reported the whole window — forever, on
            // every frame, with damage tracking that looked implemented and did
            // nothing.
            everything[0] = true;
        } else if (object.hasSelfChanged() || !before.equals(now)) {
            add(into, union(before, now));
        }
        for (var child : object.children()) {
            collectDamage(child, left, top, transform, frame, into, everything, backdrops);
        }
    }

    /// A box with a `backdrop-filter`, as the damage sees it: its own rectangle,
    /// and the one its filters read, both in physical pixels.
    private record BackdropDamage(DamageRect box, DamageRect reads) {}

    /// Adds to `rects` every frosted box whose filters read some of them.
    ///
    /// A change under a frosted box changes the frost, and not only where it
    /// changed: a blur spreads it over the box, and a change just outside the
    /// box reaches in. And inside the box, what is left of last frame is
    /// frosted already, so the box cannot be repainted in part. Again until
    /// nothing is added, since a box added can be under another.
    private static void widenForBackdrops(List<DamageRect> rects, List<BackdropDamage> backdrops) {
        var pending = new ArrayList<>(backdrops);
        var grew = true;
        while (grew && !pending.isEmpty()) {
            grew = false;
            for (var iterator = pending.iterator(); iterator.hasNext(); ) {
                var backdrop = iterator.next();
                if (backdrop.box().width() <= 0 || backdrop.box().height() <= 0) {
                    iterator.remove();
                    continue;
                }
                var touched = false;
                for (var rect : rects) {
                    if (intersects(rect, backdrop.reads())) {
                        touched = true;
                        break;
                    }
                }
                if (touched) {
                    add(rects, backdrop.box());
                    iterator.remove();
                    grew = true;
                }
            }
        }
    }

    /// `clip` as [Bounds]; null when it is empty.
    private static @Nullable Bounds bounds(Clip clip) {
        if (clip.isEmpty()) {
            return null;
        }
        return new Bounds(clip.left(), clip.top(), clip.right() - clip.left(), clip.bottom() - clip.top());
    }

    /// Adds `rect`, merging it into an existing one they overlap rather than
    /// keeping both — two rectangles that touch are one upload.
    private static void add(java.util.List<DamageRect> into, DamageRect rect) {
        for (var i = 0; i < into.size(); i++) {
            if (intersects(into.get(i), rect)) {
                into.set(i, union(into.get(i), rect));
                return;
            }
        }
        into.add(rect);
    }

    private static boolean intersects(DamageRect a, DamageRect b) {
        return a.x() < b.x() + b.width()
                && b.x() < a.x() + a.width()
                && a.y() < b.y() + b.height()
                && b.y() < a.y() + a.height();
    }

    private static DamageRect union(DamageRect a, DamageRect b) {
        var x = Math.min(a.x(), b.x());
        var y = Math.min(a.y(), b.y());
        return new DamageRect(
                x,
                y,
                Math.max(a.x() + a.width(), b.x() + b.width()) - x,
                Math.max(a.y() + a.height(), b.y() + b.height()) - y);
    }

    /// Logical bounds to a physical rectangle, rounded **outward** and clamped to
    /// the frame.
    ///
    /// Outward, because a rectangle that rounded inward would leave the outermost
    /// row of antialiased pixels out of the damage and therefore un-uploaded — a
    /// one-pixel fringe of the previous frame around everything that moved.
    private static DamageRect toPhysical(@Nullable Bounds bounds, Frame frame) {
        var size = frame.pixelSize();
        if (bounds == null) {
            return new DamageRect(0, 0, 0, 0);
        }
        var scale = frame.scale().factor();
        var x = Math.clamp((int) Math.floor(bounds.left() * scale), 0, size.width());
        var y = Math.clamp((int) Math.floor(bounds.top() * scale), 0, size.height());
        var right = Math.clamp((int) Math.ceil((bounds.left() + bounds.width()) * scale), 0, size.width());
        var bottom = Math.clamp((int) Math.ceil((bounds.top() + bounds.height()) * scale), 0, size.height());
        return new DamageRect(x, y, Math.max(0, right - x), Math.max(0, bottom - y));
    }

    /// Whether anything in the tree changed on the last [#update].
    ///
    /// What decides whether a promoted subtree is blitted from the raster it has
    /// or drawn again. Exposed because that is the thing a test about layer
    /// caching has to assert on: inferring it from pixels would pass whether the
    /// raster was reused or redrawn, since both produce the same image.
    public boolean rootChanged() {
        return root != null && root.hasChanged();
    }

    /// How many promoted layers were **rasterized** during the last [#paint],
    /// as opposed to blitted from the raster they already had.
    ///
    /// The outcome rather than the flag behind it, which is what makes it worth
    /// exposing: the whole claim for layer promotion is that a frame of an
    /// opacity or transform animation costs a composite and not a repaint, and
    /// this is that claim as a number. A test asserting on pixels would pass
    /// whether the raster was reused or redrawn, because both produce the same
    /// image — which is exactly why the bug where a fading group re-rasterized
    /// itself every frame survived its own test suite.
    public int layersRepainted() {
        return layersRepainted;
    }

    /// How many promoted layers were composited at all, repainted or not.
    public int layersComposited() {
        return layersComposited;
    }

    /// How many boxes the last [#paint] actually drew.
    ///
    /// Exposed for [#boxesCulled()]'s reason, and the pair is [#layersRepainted]'s
    /// argument applied to a second optimization: a frame that culls correctly and
    /// a frame that culls nothing produce **the same image**, so no assertion on
    /// pixels can tell them apart — and a culler that quietly stopped working
    /// would cost 4× on the screen it was written for and fail no test at all.
    public int boxesPainted() {
        return boxesPainted;
    }

    /// How many subtrees the last [#paint] skipped because nothing in them could
    /// land inside the clip in force.
    ///
    /// **Subtrees, not boxes**: one count is one walk that stopped, and the boxes
    /// under it were never reached to be counted. A viewport over a long list
    /// reports a handful of these and draws the rows on screen.
    public int boxesCulled() {
        return boxesCulled;
    }

    private int layersRepainted;
    private int layersComposited;
    private int boxesPainted;
    private int boxesCulled;

    /// How many render objects are alive — diagnostics, and what a test asserts
    /// when it wants to know a subtree was reused rather than rebuilt.
    public int size() {
        return root == null ? 0 : count(root);
    }

    private static int count(RenderObject object) {
        var total = 1;
        for (var child : object.children()) {
            total += count(child);
        }
        return total;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (root != null) {
            root.close();
            root = null;
        }
        config.close();
    }

    private void requireUsable() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("a RenderTree belongs to the thread that created it, and this is not it —"
                    + " a Yoga tree may not span threads");
        }
        if (closed) {
            throw new IllegalStateException("this render tree has been closed");
        }
    }
}
