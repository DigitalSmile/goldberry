package dev.goldberry.paint.tree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.Border;
import dev.goldberry.css.image.StyleImages;
import dev.goldberry.css.value.Affine;
import dev.goldberry.image.scalable.ScalableRasters;
import dev.goldberry.layout.Align;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Position;
import dev.goldberry.natives.yoga.YogaConfig;
import dev.goldberry.natives.yoga.YogaNode;
import dev.goldberry.natives.yoga.style.Edge;
import dev.goldberry.natives.yoga.style.Gutter;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.paint.BoxPainter;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Layer;
import dev.goldberry.paint.cull.BoxInk;
import dev.goldberry.paint.cull.Ink;
import dev.goldberry.render.DamageRect;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.render.model.PhysicalSize;
import dev.goldberry.text.Paragraph;
import dev.goldberry.text.flow.TextFlow;

/// One visual node, kept between frames — a node of the retained render tree,
/// the third of the toolkit's three trees.
///
/// It owns the `YGNode`, and the [Box] it holds is the style. What it does *not*
/// own is the paint logic, which stays in [BoxPainter] as a function of the box —
/// there is one drawing routine either way, and giving each render object a
/// virtual `paint` would be inheritance where a value and a function will do.
///
/// ## What retention buys, and where
///
/// Nothing here makes a first frame faster. The whole benefit is in the second
/// frame and every one after it:
///
/// - **The Yoga node survives.** Building one is cheap; attaching a measure
///   function is not — a [dev.goldberry.natives.yoga.MeasureCallback]
///   is a confined `Arena` and a `MethodHandle` bound into native code, measured
///   at 11 µs against 0.3 µs for actually calling through it. Paid per text
///   node per frame, it would be the largest single cost of text in a layout
///   pass.
/// - **Yoga skips what did not change.** Yoga dirties a node when a style is
///   *set on it*, not when the value differs — so re-setting an unchanged width
///   every frame dirties the whole tree and the layout cache never hits. Every
///   setter here is guarded by a comparison against the box already applied, and
///   that guard is what turns retention into a layout that is skipped rather than
///   merely a tree that is not rebuilt.
///
/// ## Reconciled against a value, not mutated by widgets
///
/// A widget describes itself as an immutable [Box], and this tree is diffed
/// against that description. Widgets never touch a render
/// object. That keeps the declarative contract intact and makes the diff input an
/// immutable tree, which is the ideal thing to diff — and it means this whole
/// layer could be deleted and the toolkit would still draw, just slower.
///
/// Confined to the UI thread, like the Yoga nodes underneath it, and must be
/// closed — it holds native memory in the node and in the measure callback.
///
/// Read more: [Architecture](https://goldberry.dev/docs/overview/architecture.html#the-three-trees).
public final class RenderObject implements AutoCloseable {

    private final YogaNode node;
    private final List<RenderObject> children = new ArrayList<>();

    /// The box whose values are currently *on* the Yoga node.
    ///
    /// The comparison target for every guard below. Null until the first
    /// [#apply], which is what makes the first frame set everything.
    private @Nullable Box applied;

    /// Only percentage padding needs a second box. Keep the declaration for the next diff.
    private @Nullable Box resolved;
    private boolean containsPercentagePadding;

    /// A baseline row may ask for the first text leaf inside an otherwise ordinary wrapper.
    private boolean baseline;

    /// What this subtree draws, in this node's own coordinates — see [#ink()].
    ///
    /// [Ink#NONE] until the first [#settle], and [Ink#NONE] overlaps nothing —
    /// which is the safe way round only because a tree is always settled before
    /// it is painted, and [RenderTree#paint] refuses a tree that never was.
    private Ink ink = Ink.NONE;

    /// The inset currently *on* the node, which is not the one the box declared.
    ///
    /// An absolutely positioned child is shifted by its containing block's
    /// border before it reaches Yoga ([ContainingBlock]), so the box's own
    /// `inset` is the wrong thing to guard against: a parent that grew a border
    /// moves this child without changing a single field of its box. Kept
    /// separately rather than derived, because deriving it needs the parent's
    /// border and this object has never had a reference to its parent.
    private @Nullable Insets appliedInset;

    /// The paragraph the attached measure callback measures, by identity.
    ///
    /// Identity rather than equality, deliberately: the callback closes over one
    /// `Paragraph`, and an equal-but-distinct one would wrap against a different
    /// memo. `ParagraphCache` is what makes this stable frame to frame, which is
    /// why [dev.goldberry.widget.style.Paints.Context] shapes through
    /// it rather than letting widgets call `Paragraph.of`.
    private @Nullable Object measured;

    /// The flow the attached callback was built for.
    ///
    /// By **equality**, unlike [#measured]: a `TextFlow` is a value, two equal
    /// ones measure identically, and the cascade hands out a fresh instance on
    /// every resolution. Comparing it by identity would rebind the callback every
    /// restyle and mark the node dirty each time — which is the cost this whole
    /// guard exists to avoid.
    private @Nullable TextFlow measuredFlow;

    /// The width [ShrinkToFit] pins this box to when Yoga lays it out at its
    /// cap, or [Float#NaN] when the rule does not apply to it.
    private float cap = Float.NaN;

    /// Whether the node's width is the [#cap] rather than the box's own.
    ///
    /// The box still says `auto`, and [#apply] guards against the box, so this
    /// is what knows the value on the node is not the one the box declared.
    private boolean pinned;

    /// Whether this is a measured leaf.
    ///
    /// Fixed at construction because a node's kind cannot change: Yoga refuses
    /// children on a node with a measure function, so a text box that becomes a
    /// container is a different node rather than a reconfigured one.
    private final boolean leaf;

    RenderObject(YogaConfig config, boolean measuredLeaf) {
        this.node = YogaNode.create(config);
        this.leaf = measuredLeaf;
    }

    /// The Yoga node this object owns. Package-private: its lifetime is this
    /// object's, and handing it out would be handing out something closeable.
    YogaNode node() {
        return node;
    }

    List<RenderObject> children() {
        return children;
    }

    /// The box last applied — what the painter draws.
    @Nullable
    Box box() {
        return applied;
    }

    /// [#box()] for a walk over a tree that has been laid out, where every
    /// object has had [#update] apply a box to it.
    Box appliedBox() {
        return resolved != null
                ? resolved
                : Objects.requireNonNull(applied, "a render object is walked only after update() has applied a box");
    }

    private Box resolvePadding(Box box) {
        var padding = box.padding();
        if (padding.top() instanceof Length.Percent
                || padding.right() instanceof Length.Percent
                || padding.bottom() instanceof Length.Percent
                || padding.left() instanceof Length.Percent) {
            return box.padding(new Insets(
                    Length.points(node.layoutPadding(Edge.TOP)),
                    Length.points(node.layoutPadding(Edge.RIGHT)),
                    Length.points(node.layoutPadding(Edge.BOTTOM)),
                    Length.points(node.layoutPadding(Edge.LEFT))));
        }
        return box;
    }

    /// Yoga caches a fixed-size node by its own constraints, excluding the
    /// containing width used to resolve percentage padding.
    void refreshPadding() {
        if (!containsPercentagePadding) {
            return;
        }
        if (resolved != null && applied != null && !node.isDirty()) {
            if (leaf) {
                node.markDirty();
            } else {
                // Yoga only allows manual invalidation on measured leaves.
                var padding = applied.padding();
                if (padding.top() instanceof Length.Percent) {
                    refresh(Edge.TOP, padding.top(), resolved.padding().top());
                } else if (padding.right() instanceof Length.Percent) {
                    refresh(Edge.RIGHT, padding.right(), resolved.padding().right());
                } else if (padding.bottom() instanceof Length.Percent) {
                    refresh(Edge.BOTTOM, padding.bottom(), resolved.padding().bottom());
                } else if (padding.left() instanceof Length.Percent) {
                    refresh(Edge.LEFT, padding.left(), resolved.padding().left());
                }
            }
        }
        for (var child : children) {
            child.refreshPadding();
        }
    }

    private void refresh(Edge edge, Length declaration, Length previous) {
        node.setPadding(edge, Yoga.length(previous));
        node.setPadding(edge, Yoga.length(declaration));
    }

    boolean containsPercentagePadding() {
        return containsPercentagePadding;
    }

    /// Whether this object can take `box` without being rebuilt.
    ///
    /// Two things make it impossible. A **measured leaf and a container are
    /// different kinds of node**: Yoga asks a measure function for the size and
    /// never lays children out, so the two are not interchangeable and the
    /// wrapper refuses to mix them. And a box with a **different owner** is a
    /// different element's — reusing the node would still draw correctly, because
    /// every style is re-applied, but it would inherit a layout cache and a
    /// measure callback belonging to something else and quietly lose the benefit
    /// of both.
    boolean accepts(Box box) {
        return leaf == (box.text() != null) && applied != null && applied.owner() == box.owner();
    }

    /// Where this node was laid out, in the toolkit's own geometry.
    ///
    /// The conversion lives here rather than at each caller because this class is
    /// already the one place a `YogaNode` is touched — see [Yoga].
    ///
    /// **Read from Yoga once per frame**, by [#settle], and handed back from
    /// there afterwards. Four native downcalls and two allocations is nothing for
    /// one node and is not nothing four thousand times over — and a frame asks
    /// four separate walks where every node is: the paint pass, the damage pass,
    /// the hit-test snapshot and the ink pass below. Reading Yoga in each of them
    /// was four times the cost for four identical answers, since nothing between
    /// [RenderTree#update] and the next one can move a node.
    LogicalRect layout() {
        return placed;
    }

    /// Where Yoga put this node, as of the last [#settle].
    ///
    /// Zero until the first one, which is what an unlaid-out node has always
    /// reported — [dev.goldberry.natives.yoga.ComputedLayout]
    /// says so in as many words.
    private LogicalRect placed = LogicalRect.of(0, 0, 0, 0);

    /// See [#flip()].
    private Affine flip = Affine.IDENTITY;

    /// What this subtree draws, in **this node's own coordinates** — its border
    /// box's top-left corner is the origin, and its own transform is not applied.
    ///
    /// Read by the painter to skip a subtree that cannot put a pixel inside the
    /// clip in force. Recomputed once per layout pass by [#settle],
    /// because it is a function of where Yoga put everything and of nothing
    /// else.
    Ink ink() {
        return ink;
    }

    /// Reads where Yoga put this subtree and recomputes its [#ink], reporting
    /// the answer in the **parent's** coordinates.
    ///
    /// Bottom-up in one pass, because a parent's answer is its children's — and
    /// once per frame rather than once per paint, so a tree painted twice (a
    /// damage pass and a full one) measures nothing twice.
    ///
    /// The return value is what it is so that `layout()` is read **once per
    /// node**. That is four native downcalls and two allocations a time, and a
    /// parent asking its children where they are would double every one of them
    /// across a tree that can be five thousand nodes deep in this application —
    /// which is the whole measurable cost of this pass.
    ///
    /// **The child's transform is applied here and its parent's is not.** A
    /// transform is written in the box's own coordinates, so `compose` anchors it
    /// at the child's position *within its parent* rather than at its absolute
    /// one — which differs from the painter's anchor by exactly the translation
    /// the painter applies afterwards, and therefore composes to the same matrix.
    Ink settle() {
        var before = placed;
        placed = Yoga.rect(node.layout());
        var layout = placed;
        if (applied != null) {
            var current = resolvePadding(applied);
            // A fixed-size leaf can keep its rectangle while its containing block changes width.
            if (current != applied && (resolved == null || !resolved.padding().equals(current.padding()))) {
                selfChanged = true;
                contentChanged = true;
                changed = true;
            }
            resolved = current == applied ? null : current;
        }
        // **Nothing in this subtree can have moved**, so the ink measured for it
        // last frame is still the ink, and the `placed` rectangles under it are
        // still where Yoga put them -- they are relative to *this* node, and this
        // node has not changed shape.
        //
        // The two halves are both needed and neither implies the other.
        // `changed` is the box diff over the whole subtree, so it catches a
        // decoration that grew a ring, a text node rebound to a longer paragraph,
        // a child added. `placed` catches everything Yoga decided: a flex sibling
        // that grew and squeezed this node is a layout this node's own boxes know
        // nothing about. With the same styles throughout and the same rectangle
        // to lay them out in, Yoga is a function and its answer is the one
        // already read.
        //
        // This is what makes **scrolling** cost nothing here: a viewport moves by
        // a `transform` on one box, so exactly one node is `changed` and the
        // thousand under it are skipped at the first one whose rectangle held.
        if (!changed && layout.equals(before)) {
            return inParentSpace(ink, layout);
        }
        // A culled or fully opaque box can skip its layer until after this frame's change flag resets.
        if (contentChanged) {
            if (layer != null) {
                layer.valid(false);
            }
            if (clipLayer != null) {
                clipLayer.valid(false);
                clipHoldsGpu = false;
            }
        }
        var union = applied == null ? Ink.NONE : BoxInk.of(appliedBox(), layout.width(), layout.height());
        containsPercentagePadding = resolved != null;
        for (var child : children) {
            union = union.union(child.settle());
            containsPercentagePadding |= child.containsPercentagePadding;
        }
        if (applied != null) {
            // A `filter` blurs or shadows the whole subtree, so it reaches past
            // what the children drew as well as past the box.
            var reach = applied.presence().compositing().reach();
            union = new Ink(
                    union.left() - reach[0],
                    union.top() - reach[1],
                    union.right() + reach[2],
                    union.bottom() + reach[3]);
        }
        ink = union;
        // Laid out again, so the children's rectangles against this one are
        // news -- and they have all just been read. A subtree skipped above was
        // asked when it was last laid out, and nothing in it has moved since.
        OverflowWatch.inspect(this);
        return inParentSpace(union, layout);
    }

    /// `union`, measured in this node's coordinates, expressed in its parent's.
    private Ink inParentSpace(Ink union, LogicalRect layout) {
        var shifted = union.shiftedBy(layout.left(), layout.top());
        if (applied == null) {
            return shifted;
        }
        return shifted.mappedBy(RenderTree.compose(
                Affine.IDENTITY, appliedBox(), layout.left(), layout.top(), layout.width(), layout.height(), flip));
    }

    /// The move layout animation draws this box with, in its own coordinates:
    /// identity unless it has a `view-transition-name` and is travelling. See
    /// [LayoutMotion].
    Affine flip() {
        return flip;
    }

    /// Sets [#flip()]. A new one moves what is drawn without changing what
    /// this node's own raster holds, as a `transform` does, so it is a change
    /// for damage and for an ancestor's raster and not for this node's.
    ///
    /// @return whether it changed
    boolean flip(Affine next) {
        if (next.equals(flip)) {
            return false;
        }
        flip = next;
        changed = true;
        return true;
    }

    /// Something under this node moved by [#flip(Affine)]: the ink it reports
    /// is out of date, and a raster that bakes the descendant in is too.
    void descendantMoved() {
        changed = true;
        contentChanged = true;
    }

    /// Puts `box` on the Yoga node, touching only what changed.
    ///
    /// Every branch here is a guard, and the guards are the point. Yoga marks a
    /// node dirty on any `YGNodeStyleSet*` call regardless of whether the value
    /// differs, so an unguarded version of this method would dirty every node
    /// every frame and Yoga's layout cache would never hit once — which is the
    /// same amount of work as throwing the tree away, with the memory management
    /// of keeping it.
    private void apply(Box box, Insets inset, boolean needsBaseline) {
        var previous = applied;
        applied = box;

        if (previous == null || previous.direction() != box.direction()) {
            node.setFlexDirection(Yoga.direction(box.direction()));
        }
        // Which side a row starts at. Set on every node rather than left to
        // Yoga's inheritance: the cascade has already inherited it.
        if (previous == null
                || previous.presence().direction() != box.presence().direction()) {
            node.setDirection(Yoga.writing(box.presence().direction()));
        }
        if (previous == null || previous.justifyContent() != box.justifyContent()) {
            node.setJustifyContent(Yoga.justify(box.justifyContent()));
        }
        if (previous == null || previous.alignItems() != box.alignItems()) {
            node.setAlignItems(Yoga.align(box.alignItems()));
        }
        if (previous == null || previous.alignSelf() != box.alignSelf()) {
            node.setAlignSelf(Yoga.align(box.alignSelf()));
        }
        // Read by Yoga only when the container wraps, and set unconditionally
        // anyway: "does this box wrap" is a question about the box next frame as
        // well as this one, and a value the engine ignores costs one foreign
        // call on the frame it changes.
        if (previous == null || previous.alignContent() != box.alignContent()) {
            node.setAlignContent(Yoga.align(box.alignContent()));
        }
        if (previous == null || previous.wrap() != box.wrap()) {
            node.setFlexWrap(Yoga.wrap(box.wrap()));
        }
        if (previous == null || !previous.width().equals(box.width())) {
            node.setWidth(Yoga.length(box.width()));
        }
        if (previous == null || !previous.height().equals(box.height())) {
            node.setHeight(Yoga.length(box.height()));
        }
        // The four limits, together, because they arrive together. Skipped
        // wholesale when neither frame had any -- which is nearly every node --
        // so a box that never mentions a minimum costs one comparison rather
        // than four foreign calls.
        var limits = box.limits();
        if (previous == null ? !limits.isNone() : !previous.limits().equals(limits)) {
            node.setMinWidth(Yoga.length(limits.minWidth()));
            node.setMaxWidth(Yoga.length(limits.maxWidth()));
            node.setMinHeight(Yoga.length(limits.minHeight()));
            node.setMaxHeight(Yoga.length(limits.maxHeight()));
        }
        // Before padding, because that is the order the box model reads in and
        // the order a reader looking for one of the two expects to find it.
        // Per edge for padding's reason, and `Length.AUTO` on an edge reaches
        // Yoga's own `YGNodeStyleSetMarginAuto` — which is what `margin: 0 auto`
        // resolves to and what absorbs the free space beside the node.
        var margin = box.margin();
        // `Insets.ZERO` on a first apply is skipped wholesale, which `limits`
        // does for the same reason: Yoga's own default margin is zero, so a box
        // that never mentions one costs a single comparison rather than four
        // foreign calls on the frame it first appears. Margin is rarer than
        // padding in this catalog, so that is nearly every node.
        if (previous == null ? !margin.equals(Insets.ZERO) : !previous.margin().equals(margin)) {
            node.setMargin(Edge.TOP, Yoga.length(margin.top()));
            node.setMargin(Edge.RIGHT, Yoga.length(margin.right()));
            node.setMargin(Edge.BOTTOM, Yoga.length(margin.bottom()));
            node.setMargin(Edge.LEFT, Yoga.length(margin.left()));
        }
        var padding = box.padding();
        if (previous == null || !previous.padding().equals(padding)) {
            // Per edge rather than Edge.ALL, because `padding: 0 12px` is what a
            // control wants and Yoga resolves the more specific edge over ALL
            // only if both are set.
            node.setPadding(Edge.TOP, Yoga.length(padding.top()));
            node.setPadding(Edge.RIGHT, Yoga.length(padding.right()));
            node.setPadding(Edge.BOTTOM, Yoga.length(padding.bottom()));
            node.setPadding(Edge.LEFT, Yoga.length(padding.left()));
        }
        // The border takes room outside the padding, as in CSS: the painter
        // draws it at the box's edge and the content starts inside both.
        var border = box.decoration().border();
        if (previous == null || !sameBorderWidths(previous.decoration().border(), border)) {
            node.setBorder(Edge.TOP, (float) border.top().width());
            node.setBorder(Edge.RIGHT, (float) border.right().width());
            node.setBorder(Edge.BOTTOM, (float) border.bottom().width());
            node.setBorder(Edge.LEFT, (float) border.left().width());
        }
        if (previous == null
                || previous.presence().boxSizing() != box.presence().boxSizing()) {
            node.setBoxSizing(Yoga.sizing(box.presence().boxSizing()));
        }
        // Per gutter rather than `Gutter.ALL`, because `row-gap` and
        // `column-gap` may differ; `gap: 8px` simply sets both the same.
        if (previous == null || !previous.rowGap().equals(box.rowGap())) {
            node.setGap(Gutter.ROW, Yoga.length(box.rowGap()));
        }
        if (previous == null || !previous.columnGap().equals(box.columnGap())) {
            node.setGap(Gutter.COLUMN, Yoga.length(box.columnGap()));
        }
        if (previous == null || previous.flexGrow() != box.flexGrow()) {
            node.setFlexGrow((float) box.flexGrow());
        }
        if (previous == null || previous.flexShrink() != box.flexShrink()) {
            node.setFlexShrink((float) box.flexShrink());
        }
        if (previous == null || !previous.flexBasis().equals(box.flexBasis())) {
            node.setFlexBasis(Yoga.length(box.flexBasis()));
        }
        if (previous == null || previous.position() != box.position()) {
            node.setPositionType(Yoga.position(box.position()));
        }
        // Yoga's half of `overflow`: a node that is not VISIBLE does not grow to
        // contain a child that overruns it. Without this a viewport would simply
        // stretch to its content and there would be nothing to scroll — the
        // clip in the painter hides the overflow, and this is what *creates* it.
        if (previous == null || previous.overflow() != box.overflow()) {
            node.setOverflow(Yoga.overflow(box.overflow()));
        }
        // `Double.compare`, since `auto` is a NaN and a NaN is never `==` itself:
        // the plain comparison would write it to the node on every frame.
        if (previous == null || Double.compare(previous.aspectRatio(), box.aspectRatio()) != 0) {
            node.setAspectRatio((float) box.aspectRatio());
        }
        // Against `appliedInset` rather than against `previous.inset()`, because
        // the value on the node is the box's inset shifted by the containing
        // block's border and the box does not carry that ([ContainingBlock]).
        // Guarding on the declared inset would leave a child where it was when
        // only its parent's border had changed.
        if (!inset.equals(appliedInset)) {
            appliedInset = inset;
            // Per edge, like padding, and for the same reason: Yoga resolves the
            // more specific edge over `Edge.ALL` only when both are set, so a
            // node that named one edge and left the rest undefined would keep
            // whichever ALL had been given.
            node.setPosition(Edge.TOP, Yoga.length(inset.top()));
            node.setPosition(Edge.RIGHT, Yoga.length(inset.right()));
            node.setPosition(Edge.BOTTOM, Yoga.length(inset.bottom()));
            node.setPosition(Edge.LEFT, Yoga.length(inset.left()));
        }

        applyMeasure(box, needsBaseline);
        baseline = needsBaseline;
    }

    /// Attaches, keeps or replaces the measure function.
    ///
    /// The `keep` case is the one this class exists for. A paragraph that is the
    /// same instance as last frame's measures the same way, so the callback
    /// already bound is correct and rebinding it would cost an `Arena` and a
    /// native stub to arrive at the same behaviour.
    private void applyMeasure(Box box, boolean needsBaseline) {
        var text = box.text();
        if (text == null) {
            if (measured != null || needsBaseline != baseline) {
                node.setMeasureFunction(null, needsBaseline ? this::firstBaseline : null);
                measured = null;
            }
            return;
        }
        var paragraph = text.paragraph();
        var flow = text.flow();
        if (measured == paragraph && flow.equals(measuredFlow) && baseline == needsBaseline) {
            return;
        }
        // A different paragraph: different text, a different font, or the cache
        // evicted the old one. **Or the same paragraph measured by a different
        // rule** -- `white-space` is what decides whether the callback takes the
        // width Yoga offers or reports its own, so a restyle that changes it has
        // to rebind even though the text did not change.
        node.setMeasureFunction(
                Yoga.measure(paragraph.measureFunction(flow)), needsBaseline ? this::firstBaseline : null);
        // And then say so, because **Yoga does not dirty a node when its measure
        // function is replaced**. It dirties on a style change, and the text is
        // not a style — from Yoga's point of view nothing about this node
        // changed, so it would reuse the height it cached for the *previous*
        // paragraph. That is a wrong layout with no error: a one-line height
        // reported for text that wraps to six.
        //
        // This never came up while the tree was thrown away every frame, because
        // a node built this frame has no cached measurement to reuse. It is the
        // first bug that only exists because the tree is kept, and
        // [YogaNode#markDirty()] documents itself as the call for exactly this.
        node.markDirty();
        measured = paragraph;
        measuredFlow = flow;
    }

    /// Yoga supplies the border box. The first line starts inside the same edges the painter uses.
    private double firstBaseline(double width, double height) {
        var position = textBaseline(width, height);
        return Double.isFinite(position) ? position : height;
    }

    private double textBaseline(double width, double height) {
        var box = resolvePadding(Objects.requireNonNull(applied));
        var text = box.text();
        if (text == null) {
            RenderObject absolute = null;
            for (var child : children) {
                if (Objects.requireNonNull(child.applied).position() == Position.ABSOLUTE) {
                    if (absolute == null && child.leaf && box.alignItems() == Align.CENTER) {
                        absolute = child;
                    }
                } else if (child.leaf || !child.children.isEmpty()) {
                    var first = child.baselineInParent(box, height);
                    if (Double.isFinite(first)) {
                        return first;
                    }
                }
            }
            // Single-line editors position the value alongside the caret and selection.
            return absolute == null ? Double.NaN : absolute.baselineInParent(box, height);
        }
        var edges = BoxEdges.content(box, width, height);
        var available = text.flow().wraps() && Double.isFinite(width)
                ? Math.max(0, width - edges.horizontal())
                : Paragraph.UNCONSTRAINED;
        var paragraph = text.paragraph();
        var first = paragraph.layout(available, text.flow()).lines().getFirst();
        return edges.top() + paragraph.ascentOf(first);
    }

    private double baselineInParent(Box parent, double height) {
        var layout = node.layout();
        double top = layout.top();
        // During measurement Yoga may ask before it has placed the child.
        if (!Float.isFinite(layout.height()) && parent.alignItems() == Align.CENTER && leaf) {
            var text = Objects.requireNonNull(Objects.requireNonNull(applied).text());
            top = (height - text.paragraph().font().lineHeight()) / 2;
        }
        return top + textBaseline(layout.width(), layout.height());
    }

    /// Replaces this object's children with `next`, reusing what it can.
    ///
    /// Matched by position and then checked with [#accepts], which is enough
    /// because the **element tree has already done the keyed diff**: by the
    /// time a box tree exists, the order is stable and a node that moved
    /// moved for a reason. A mismatch costs a rebuilt subtree, never a wrong
    /// result.
    ///
    /// @return whether the child list changed, so the caller can avoid touching
    ///         Yoga's child list — which dirties the node — when it did not
    /// `children` in `order`: a stable sort, so equal orders keep document
    /// order, and the list itself when every child has the same order, which
    /// is nearly always.
    ///
    /// Layout, paint and the hit test all read the render tree's children, so
    /// they all see this order. Focus moves through the element tree and keeps
    /// document order, as CSS has it.
    static List<Box> inOrder(List<Box> children) {
        if (children.size() < 2) {
            return children;
        }
        var first = children.getFirst().presence().order();
        var reordered = false;
        for (var child : children) {
            reordered |= child.presence().order() != first;
        }
        if (!reordered) {
            return children;
        }
        var sorted = new ArrayList<>(children);
        sorted.sort(Comparator.comparingInt(child -> child.presence().order()));
        return sorted;
    }

    private boolean reconcileChildren(
            List<Box> next, Box parent, YogaConfig config, ShrinkToFit shrink, LayoutMotion motion) {
        var changed = false;

        for (var i = 0; i < next.size(); i++) {
            var box = next.get(i);
            var existing = i < children.size() ? children.get(i) : null;
            if (existing != null && existing.accepts(box)) {
                // OR-ed in, not discarded: a promoted ancestor's raster is only
                // reusable if *nothing* under it changed, and a child three
                // levels down is under it.
                changed |= existing.update(box, parent, config, shrink, motion);
                continue;
            }
            if (existing != null) {
                // Not interchangeable. Detach and close it; the replacement takes
                // its place in the list.
                node.removeChild(existing.node);
                existing.close();
            }
            var built = new RenderObject(config, box.text() != null);
            built.update(box, parent, config, shrink, motion);
            if (existing != null) {
                children.set(i, built);
            } else {
                children.add(built);
            }
            node.insertChild(built.node, i);
            changed = true;
        }

        // Anything the new list did not reach is gone from the tree.
        while (children.size() > next.size()) {
            var extra = children.removeLast();
            node.removeChild(extra.node);
            extra.close();
            changed = true;
        }
        return changed;
    }

    // --- layers ------------------------------------------------------------

    /// The raster of this node's subtree, kept between frames while it is valid.
    ///
    /// Null unless this node is promoted, which almost none are.
    private @Nullable Layer layer;

    /// The bounds the current [#layer] was allocated for.
    private RenderTree.@Nullable Bounds layerBounds;

    /// Whether anything in this subtree changed on the most recent update.
    ///
    /// What decides whether a cached raster can be blitted again. It is the
    /// guards in [#apply] paying a second dividend: they already know whether a
    /// value differed, and this is that answer propagated upward.
    private boolean changed = true;

    /// Whether **this node's own box** changed, ignoring its children.
    ///
    /// [#changed] is the subtree's answer and is what a promoted layer reads;
    /// this is the node's own, and it is what damage tracking reads. The two have
    /// to be separate: a parent whose child moved is "changed" for the layer's
    /// purposes and has not itself moved a pixel, so damaging its whole rectangle
    /// would report the entire window dirty every time anything in it did
    /// anything.
    private boolean selfChanged = true;

    /// Whether this node's **raster** needs redrawing, ignoring the `opacity` and
    /// `transform` that are applied to its blit rather than inside its layer.
    ///
    /// Includes its descendants: their own opacity and transform *are* baked in.
    private boolean contentChanged = true;

    /// Where this node was drawn last frame, in physical pixels, or null the
    /// first time.
    ///
    /// Kept so that a node which *moved* damages both the place it left and the
    /// place it arrived. Damaging only the new one leaves the old drawing on
    /// screen, which is the classic partial-repaint artefact.
    private @Nullable DamageRect lastRect;

    /// [StyleImages#generation()] when this node was last updated: how many
    /// pictures had arrived, so the next update can tell whether one more has.
    private long picturesSeen = -1;

    /// Whether `box` may draw a picture that arrives later: one a stylesheet
    /// named, in its background or its border, or one its painter draws, whose
    /// raster for the size it is drawn at may still be on its way.
    private static boolean namesPictures(Box box) {
        return box.fill().hasPictures() || box.decoration().borderImage().isDrawn() || box.painting() != null;
    }

    void paintOne(Frame frame, Box box, LogicalRect layout, Affine transform) {
        if (namesPictures(box)) {
            ScalableRasters.paint(this, () -> BoxPainter.paintOne(frame, box, layout, transform));
        } else {
            BoxPainter.paintOne(frame, box, layout, transform);
        }
    }

    /// Whether this node's raster needs redrawing — see [#contentChanged].
    boolean hasContentChanged() {
        return contentChanged;
    }

    boolean hasSelfChanged() {
        return selfChanged;
    }

    @Nullable
    DamageRect lastRect() {
        return lastRect;
    }

    void rememberRect(DamageRect rect) {
        this.lastRect = rect;
    }

    /// Whether this node composites through a layer of its own.
    ///
    /// **The policy, stated in one place.** A node is promoted when it is
    /// translucent *and has children*, because that is exactly where CSS's group
    /// opacity and Goldberry's per-box alpha multiply give different answers —
    /// faded separately, a lower child shows through an upper one.
    ///
    /// A translucent **leaf** is deliberately not promoted. Its own background,
    /// border and text can overlap each other, so a layer would differ there too
    /// — by a fraction of a level along an antialiased edge — and paying an
    /// allocation and a blit for every faded label to fix that would be a poor
    /// trade. `:disabled` at 45% is the case that matters and it is a
    /// control with children.
    ///
    /// Fully transparent is not promoted either: there is nothing to composite,
    /// and the ordinary path already draws nothing.
    boolean isPromoted() {
        if (applied == null) {
            return false;
        }
        // `clip-path`, `mix-blend-mode` and `isolation` make a group of any
        // box, a leaf included: the clip is cut out of the raster and the
        // blend is how the raster is composited.
        return applied.presence().compositing().needsLayer()
                || (applied.opacity() < 1 && applied.opacity() > 0 && !children.isEmpty());
    }

    /// The layer for `bounds`, reused if the one held still fits and is good.
    ///
    /// Reallocated when the size changes, which is a resize or a layout that
    /// moved something — and marked stale when anything in the subtree changed,
    /// which is what makes an animating node a blit rather than a repaint.
    Layer layerFor(RenderTree.Bounds bounds, DisplayScale scale) {
        var size = new PhysicalSize(Math.max(1, (int) Math.ceil(bounds.width() * scale.factor())), Math.max(1, (int)
                Math.ceil(bounds.height() * scale.factor())));

        if (layer == null || layer.isClosed() || !layer.size().equals(size)) {
            if (layer != null) {
                layer.close();
            }
            layer = Layer.of(size);
        }
        // Settle invalidates changed content. The bounds can still move it within the raster.
        if (!bounds.equals(layerBounds)) {
            layer.valid(false);
        }
        layerBounds = bounds;
        return layer;
    }

    /// The layer as it was last drawn, if that was at `bounds` and it is still
    /// good; otherwise null. Asks without changing anything: what a
    /// `backdrop-filter` drawing what is under it blits, rather than drawing
    /// this subtree a second time.
    @Nullable
    Layer layerIfCurrent(RenderTree.Bounds bounds) {
        return layer != null && layer.isValid() && bounds.equals(layerBounds) ? layer : null;
    }

    /// The same, for [#clipLayer]: if it was last drawn at `bounds` and
    /// `alpha` and is still good.
    @Nullable
    Layer clipLayerIfCurrent(RenderTree.Bounds bounds, double alpha) {
        return clipLayer != null && clipLayer.isValid() && bounds.equals(clipLayerBounds) && alpha == clipLayerAlpha
                ? clipLayer
                : null;
    }

    /// The raster of this node's **children**, cut to its rounded corners, kept
    /// between frames while it is valid.
    ///
    /// Null unless this node clips its children to a `border-radius`, which
    /// almost none do: a box with square corners, or one that clips nothing,
    /// never allocates it.
    private @Nullable Layer clipLayer;

    /// The bounds and the opacity the current [#clipLayer] was drawn with.
    private RenderTree.@Nullable Bounds clipLayerBounds;

    private double clipLayerAlpha = Double.NaN;

    /// The layer the children are drawn into when this node clips them to its
    /// rounded corners, reused while it still fits and nothing under it changed.
    ///
    /// [#layerFor]'s rules, with one difference: the children are drawn at the
    /// opacity accumulated above them, which is baked into the raster rather
    /// than applied to the composite, so a change in it is a change in the
    /// raster.
    Layer clipLayerFor(RenderTree.Bounds bounds, DisplayScale scale, double alpha) {
        var size = new PhysicalSize(Math.max(1, (int) Math.ceil(bounds.width() * scale.factor())), Math.max(1, (int)
                Math.ceil(bounds.height() * scale.factor())));
        if (clipLayer == null || clipLayer.isClosed() || !clipLayer.size().equals(size)) {
            if (clipLayer != null) {
                clipLayer.close();
            }
            clipLayer = Layer.of(size);
        }
        if (!bounds.equals(clipLayerBounds) || alpha != clipLayerAlpha) {
            clipLayer.valid(false);
        }
        clipLayerBounds = bounds;
        clipLayerAlpha = alpha;
        return clipLayer;
    }

    /// Whether the children asked for a GPU layer the last time they were drawn
    /// through [#clipLayer]. Such a subtree is clipped to the rectangle instead.
    private boolean clipHoldsGpu;

    /// Whether this node's children are known to place a GPU layer, as of the
    /// last time they were drawn and with nothing under the node changed since.
    ///
    /// A change under the node clears the answer for one frame. The children are
    /// then tried through the rounded layer again, because the GPU content may
    /// have left the subtree.
    boolean clipHoldsGpu() {
        return clipHoldsGpu;
    }

    /// See [#clipHoldsGpu()].
    void clipHoldsGpu(boolean value) {
        clipHoldsGpu = value;
    }

    /// Whether this subtree changed on the last update — diagnostics, and what a
    /// test asserts when it wants to know a layer was reused.
    boolean hasChanged() {
        return changed;
    }

    /// This object brought up to date with `box`, children and all.
    ///
    /// @param parent the parent, or null for the root. Its
    ///               padding box is this box's containing block ([ContainingBlock])
    ///               and its direction decides [ShrinkToFit]
    /// @param shrink told of every box [ShrinkToFit] applies to that this pass
    ///               lays out again
    /// @param motion told of every box with a `view-transition-name`
    /// @return whether anything in this subtree changed, which is what a promoted
    ///         ancestor needs to know to decide its raster is still good
    boolean update(Box box, @Nullable Box parent, YogaConfig config, ShrinkToFit shrink, LayoutMotion motion) {
        // Compared before `apply` overwrites it. Everything that affects what is
        // drawn, not only what Yoga reads: a background that changed needs a
        // repaint even though the layout is untouched.
        //
        // Three questions, and one flag used to answer all of them, which is why
        // a fading group re-rasterized itself every frame:
        //
        //   1. Does the *screen* look different? -> `selfChanged`. Damage.
        //   2. Does an *ancestor's* raster need redrawing? -> `changed`. An
        //      ancestor bakes in this node's finished blit, alpha and matrix
        //      included, so both count.
        //   3. Does *this node's own* raster need redrawing? -> `contentChanged`.
        //      Its `opacity` and `transform` are applied to the blit, not inside
        //      the layer, so neither does.
        //
        // (3) is the one a node is promoted for. Answering it with (1) would
        // make an opacity transition invalidate the very raster it exists to
        // reuse.
        var previous = applied;
        // The inset that will reach Yoga, which is the box's own only when
        // nothing shifts it ([ContainingBlock]). Resolved here rather than inside
        // `apply` because it needs the parent's border, which `apply` has no
        // reason to take.
        //
        // Nothing below counts it as a change, and that is checked rather than
        // assumed. The only thing that shifts a child without touching its own
        // box is its **parent's** border — which `sameAppearance` compares, so
        // the parent is `selfChanged` and its rectangle is damaged; and a child
        // that moved out from under it is caught by `collectDamage` comparing
        // where it was against where it is, which is a comparison of results
        // rather than of styles and does not care why it moved.
        // The root's containing block is the window, which has no border to be
        // placed inside of, so nothing shifts.
        var blockBorder = parent == null ? Border.NONE : parent.decoration().border();
        var inset = ContainingBlock.insetFor(box.position(), box.inset(), blockBorder);
        // A box that names a picture draws more once the picture has arrived,
        // and its box is the same value before and after: the address is what
        // the cascade carries, not the pixels. So it counts as changed whenever
        // a picture has arrived since it was last updated. A painted box too: a
        // raster of a scalable image it draws arrives the same way.
        var pictures = StyleImages.generation();
        var pictureArrived = picturesSeen != pictures && namesPictures(box);
        picturesSeen = pictures;
        selfChanged = previous == null || pictureArrived || !sameAppearance(previous, box);
        contentChanged = previous == null || pictureArrived || !sameRaster(previous, box);
        changed = selfChanged;
        if (box.transform().viewTransition() != null) {
            motion.named();
        }
        var needsBaseline = box.alignSelf() == Align.BASELINE
                || (parent != null && parent.alignItems() == Align.BASELINE && box.alignSelf() == Align.AUTO);
        apply(box, inset, needsBaseline);
        if (!box.children().isEmpty() || !children.isEmpty()) {
            // This box's own padding box is the containing block for every
            // absolutely positioned child of it.
            var childrenChanged = reconcileChildren(inOrder(box.children()), box, config, shrink, motion);
            changed |= childrenChanged;
            // A descendant's own opacity and transform *are* baked into this
            // node's raster, so a child changing anything invalidates it.
            contentChanged |= childrenChanged;
        }
        shrinkToFit(previous, box, parent, shrink);
        return changed;
    }

    /// Keeps, drops or offers this box's [ShrinkToFit] pin, once the box and
    /// everything under it has been applied.
    ///
    /// Dirty is Yoga's word for "will be laid out again", and Yoga marks a node
    /// dirty when anything under it changes. So a pinned node that is dirty
    /// has content that may no longer reach the cap, and it is measured again
    /// with its own width; one that is clean keeps the width it was pinned to.
    private void shrinkToFit(@Nullable Box previous, Box box, @Nullable Box parent, ShrinkToFit shrink) {
        cap = ShrinkToFit.cap(box, parent);
        if (pinned && (Float.isNaN(cap) || node.isDirty())) {
            pinned = false;
            // Unless `apply` has just put a new width on the node, which
            // replaced the pin already.
            if (previous != null && previous.width().equals(box.width())) {
                node.setWidth(Yoga.length(box.width()));
            }
        }
        if (!pinned && !Float.isNaN(cap) && node.isDirty()) {
            shrink.offer(this);
        }
    }

    /// Pins this box to its [#cap] when the pass just run laid it out at least
    /// that wide, less `rounding`.
    ///
    /// Closed is a refusal rather than an error: an object offered by a
    /// reconcile that threw part-way may have been replaced since.
    ///
    /// @return whether it was pinned, which dirties it for the next pass
    boolean pinIfCapped(float rounding) {
        if (pinned || Float.isNaN(cap) || node.isClosed() || node.layout().width() + rounding < cap) {
            return false;
        }
        node.setWidth(Yoga.length(Length.points(cap)));
        pinned = true;
        return true;
    }

    /// Whether two boxes would draw the same thing **into a layer** — that is,
    /// ignoring the two properties applied to the composite rather than to the
    /// raster.
    ///
    /// Only meaningful for a promoted node, and only used there.
    private static boolean sameRaster(Box a, Box b) {
        return (a.opacity() == b.opacity() && a.transform().equals(b.transform()))
                ? sameAppearance(a, b)
                // Compare everything else by putting this box's blit properties
                // onto the other one: cheaper to reason about than a second
                // fifteen-line comparison that has to be kept in step with the
                // first.
                : sameAppearance(a, b.opacity(a.opacity()).transform(a.transform()));
    }

    /// Whether two boxes would draw the same thing, **not counting children**.
    ///
    /// `Box.equals` would answer this and would walk the whole subtree to do it,
    /// once per node — which is quadratic in the depth of the tree and would cost
    /// more than the repaint it is trying to avoid. The children are compared by
    /// the recursion instead, each one exactly once.
    ///
    /// Most of these comparisons are reference checks in practice: a cached
    /// `ComputedStyle` hands `Box.style` the same `Decoration`, `Insets` and
    /// `Transform` instances every frame.
    private static boolean sameAppearance(Box a, Box b) {
        // The whole fill and not only its colour: a gradient layer, or a
        // `background-position` moving one, changes ink with the colour held.
        return a.fill().equals(b.fill())
                && a.opacity() == b.opacity()
                && a.decoration().equals(b.decoration())
                && a.transform().equals(b.transform())
                && a.direction() == b.direction()
                && a.justifyContent() == b.justifyContent()
                && a.alignItems() == b.alignItems()
                // The four Yoga reads and the one paint order that were missing,
                // and each of them moves ink. `flex-wrap` is the one that found
                // it: a row that starts wrapping puts its third child on a second
                // line without changing a single field of that child's box, so a
                // subtree "unchanged" by this comparison had every rectangle in
                // it move. `overflow` and the presence change what is
                // drawn rather than where -- a box that starts clipping, one
                // that starts painting over its siblings, and one that is
                // hidden or shown.
                && a.alignSelf() == b.alignSelf()
                && a.alignContent() == b.alignContent()
                && a.wrap() == b.wrap()
                && a.limits().equals(b.limits())
                && a.overflow() == b.overflow()
                && a.presence().equals(b.presence())
                && a.width().equals(b.width())
                && a.height().equals(b.height())
                && a.margin().equals(b.margin())
                && a.padding().equals(b.padding())
                && sameBorderWidths(a.decoration().border(), b.decoration().border())
                && a.rowGap().equals(b.rowGap())
                && a.columnGap().equals(b.columnGap())
                && a.flexGrow() == b.flexGrow()
                && a.flexShrink() == b.flexShrink()
                && a.flexBasis().equals(b.flexBasis())
                && a.position() == b.position()
                && a.inset().equals(b.inset())
                && Objects.equals(a.text(), b.text())
                && Objects.equals(a.icon(), b.icon())
                && Objects.equals(a.mark(), b.mark())
                // The painter, which is the one piece of a box whose *contents*
                // this class cannot see. A `canvas`, a `sparkline`, a chart
                // surface and a colour plane all draw through one, and a box
                // whose painter changed must not be called unchanged: the node
                // would keep last frame's pixels and, in a promoted layer, not
                // even be re-rastered.
                //
                // Compared by identity, because a `Painter` is a lambda and there
                // is nothing else to compare. The consequence is worth stating:
                // a widget that mints a fresh painter on every build is damaged
                // on every build. That is the safe answer -- a new lambda may
                // close over new data, and this class has no way to know it does
                // not -- and a widget that wants otherwise holds its painter
                // rather than writing it inline.
                && Objects.equals(a.painting(), b.painting());
    }

    /// Frees this node and everything under it.
    ///
    /// [YogaNode#close()] already frees a subtree child-first and closes each
    /// measure callback on the way, so detaching every descendant here would be
    /// undoing the tree in order to let Yoga undo it again. What is left to do is
    /// drop this object's own references, so a caller holding one cannot reach a
    /// node that has been freed.
    @Override
    public void close() {
        if (layer != null) {
            layer.close();
            layer = null;
        }
        if (clipLayer != null) {
            clipLayer.close();
            clipLayer = null;
        }
        if (node.isClosed()) {
            forget();
            return;
        }
        var parent = node.parent();
        if (parent != null) {
            // A subtree being replaced rather than a whole tree being torn down:
            // `YogaNode.close` refuses while a parent owns it, and rightly — it
            // would leave Yoga holding a dangling child.
            parent.removeChild(node);
        }
        node.close();
        forget();
    }

    /// Drops the Java-side child references whose nodes Yoga has already freed.
    private void forget() {
        for (var child : children) {
            child.forget();
        }
        children.clear();
    }

    @Override
    public String toString() {
        return "RenderObject[" + (leaf ? "text" : children.size() + " children") + "]";
    }

    /// Whether two borders take the same room: their colours and styles are
    /// paint, their widths are layout.
    private static boolean sameBorderWidths(Border a, Border b) {
        return a.top().width() == b.top().width()
                && a.right().width() == b.right().width()
                && a.bottom().width() == b.bottom().width()
                && a.left().width() == b.left().width();
    }
}
