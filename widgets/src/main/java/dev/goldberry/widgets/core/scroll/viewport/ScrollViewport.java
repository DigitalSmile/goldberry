package dev.goldberry.widgets.core.scroll.viewport;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.value.Transform;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.event.PointerEvent;
import dev.goldberry.input.handler.Anchored;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.handler.Measured;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Overflow;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.core.scroll.Scroll;
import dev.goldberry.widgets.core.scroll.ScrollAxis;
import dev.goldberry.widgets.core.scroll.ScrollBar;
import dev.goldberry.widgets.core.scroll.state.ScrollFade;
import dev.goldberry.widgets.core.scroll.state.ScrollGlide;

/// The rectangle a [Scroll] shows through: the CSS type `scroll`, the node that
/// clips, and the node that takes the wheel and the keys.
///
/// Scrolling is arithmetic on two rectangles — the viewport's and the content's —
/// and a widget cannot measure either, because `build` and `render` both run
/// before layout. So the two extents arrive on the event, resolved by the router
/// out of the snapshot the last paint left behind: [PointerEvent#bounds()] is this
/// viewport and [PointerEvent#part()] is the `scroll-content` named by
/// [#localPart()]. A [KeyEvent] carries the same two extents, which is what
/// lets `PageDown` work.
///
/// `overflow: hidden` is applied after the cascade, the way `row` and `column`
/// apply their direction: a `scroll` a stylesheet could un-clip would be a name
/// that lies, and the clip is the whole of what distinguishes this from a
/// `column` that overflows.
///
/// A wheel or a key is consumed only when it actually moved something. At the
/// top of a list a further scroll up is left unconsumed and bubbles, so the
/// viewport around it takes it; nothing here knows an ancestor exists.
///
/// Read more: [Scroll](https://goldberry.dev/docs/layout/scroll.html#the-wheel).
public record ScrollViewport(
        List<Widget> children,
        ScrollAxis axis,
        double height,
        double offsetX,
        double offsetY,
        Extent viewport,
        Extent content,
        ScrollFade fade,
        ScrollGlide glide,
        ScrollTarget onScroll,
        boolean anchored,
        ScrollShift onShift,
        @Nullable Boolean draggingVertical,
        java.util.function.BiConsumer<Boolean, Boolean> onDrag,
        java.util.function.BiConsumer<Extent, Extent> onMeasured,
        double line,
        java.util.function.DoubleConsumer onLine,
        double gutter,
        java.util.function.DoubleConsumer onGutter,
        boolean tabStopWhenFits,
        Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Handles, Measured, Anchored, Semantics {

    /// What one wheel line moves, in logical pixels.
    ///
    /// Three of these is the conventional notch — around 60px, which is what
    /// every other application on the machine does. Deriving it from a row height
    /// would be worse: a list that scrolled exactly one row per notch is markedly
    /// slower than the rest of the desktop.
    ///
    /// The default; `--gb-scroll-line` is the token that overrides it, read in
    /// `render` through [Paints.Context#length] and banked into the state,
    /// because the wheel arrives at [#onPointer] where there is no context to
    /// ask. A frame late by construction, which is [Measured]'s bargain: a paint
    /// always precedes an input.
    public static final double LINE = 20;

    /// How many lines one notch of the wheel moves. Three, which is what every
    /// other application on the machine does.
    ///
    /// Applied to the wheel and not to the keys. An arrow key means a line and
    /// [#ARROW] is one; `PageDown` means a viewport. The notch is the only unit
    /// here that is a platform convention rather than a document's own idea,
    /// which is why it is a separate number from the token an author can set:
    /// `--gb-scroll-line` says how far a line is, and three of them is a notch.
    ///
    /// A trackpad's deltas arrive as fractions of a detent, so the same
    /// multiplier turns the same gesture into the same distance; that is why
    /// [#onPointer] reads the fraction rather than the accumulated
    /// [PointerEvent#ticksY()].
    public static final int LINES_PER_NOTCH = 3;

    /// How much of a viewport `PageUp` and `PageDown` leave behind.
    ///
    /// A page that moved a whole viewport would leave nothing on screen that was
    /// there before, and the reader would have no idea whether they had missed a
    /// line. Every document reader overlaps by a little for that reason.
    public static final double PAGE_OVERLAP = 24;

    /// What an arrow key moves. A line, because that is what an arrow means in
    /// every list — and `scroll` has no rows to step through, so a line is the
    /// only unit it has.
    public static final double ARROW = LINE;

    /// The token an application overrides [#LINE] with; component metrics ship
    /// as token defaults.
    static final String LINE_TOKEN = "--gb-scroll-line";

    /// The reserved gutter, in logical pixels: 0 for overlay bars, and the width
    /// set aside for the bar when the application always shows scrollbars.
    static final String GUTTER_TOKEN = "--gb-scrollbar-gutter";

    @Override
    public String cssType() {
        return "scroll";
    }

    @Override
    public @Nullable String id() {
        return attributes.id();
    }

    @Override
    public Set<String> classes() {
        return attributes.classes();
    }

    @Override
    public List<Widget> children() {
        var nodes = new java.util.ArrayList<Widget>(3);
        nodes.add(new ScrollContent(children, axis, offsetX, offsetY, gutter));
        // The bars are **last**, so they paint over the content -- they are
        // overlay scrollbars, and paint order is the whole of what makes them
        // one. They are absolutely positioned by the stylesheet, so being in
        // the flow costs the content nothing.
        if (axis.isVertical()) {
            nodes.add(bar(true, viewport.height(), content.height(), offsetY));
        }
        if (axis.isHorizontal()) {
            nodes.add(bar(false, viewport.width(), content.width(), offsetX));
        }
        return List.copyOf(nodes);
    }

    private ScrollBar bar(boolean vertical, double along, double contentAlong, double offset) {
        return new ScrollBar(
                vertical,
                along,
                contentAlong,
                offset,
                value -> {
                    // A bar reports one axis; the other keeps what it had.
                    if (vertical) {
                        scrollTo(offsetX, value, viewport, content);
                    } else {
                        scrollTo(value, offsetY, viewport, content);
                    }
                },
                Boolean.valueOf(vertical).equals(draggingVertical),
                active -> onDrag.accept(vertical, active));
    }

    /// Told what the last frame laid this out as, so the bars can be drawn in
    /// proportion to content nobody has touched.
    @Override
    public void measured(Extent bounds, Extent part) {
        onMeasured.accept(bounds, part);
    }

    /// The content, so [PointerEvent#part()] measures the thing being moved.
    @Override
    public String localPart() {
        return "scroll-content";
    }

    /// The same node, and for a related reason: what the router anchors to is
    /// something *inside* the box that moves, not inside the one that clips.
    ///
    /// **Null when nothing asked**, which is what keeps the cost off every other
    /// viewport in the window: a `scroll` that does not preserve its offset is
    /// skipped by the router before a subtree is walked
    /// ([Anchored#anchorPart()]).
    @Override
    public @Nullable String anchorPart() {
        return anchored ? "scroll-content" : null;
    }

    /// Told that the content slid under this viewport — rows were inserted above
    /// what the reader was looking at, and the offset has to follow by the same
    /// distance for the screen to stay still.
    ///
    /// Passed straight up. The arithmetic is the state's, because the clamp
    /// needs the extents and the extents live there.
    @Override
    public void contentShifted(double dx, double dy) {
        onShift.shiftBy(dx, dy);
    }

    /// A viewport is a Tab stop: the arrows, `PageUp`, `PageDown`, `Home` and
    /// `End` act when it has focus.
    ///
    /// Unless its scroll asked to be one only when there is something to
    /// scroll ([Scroll#tabStopOnlyWhenScrollable()]); then it is one while
    /// its content overflows on its axis, as the last measurement says.
    @Override
    public boolean isFocusable() {
        if (tabStopWhenFits) {
            return true;
        }
        // Half a pixel, [ScrollStick]'s tolerance: layout rounding is not
        // something to scroll.
        return (axis.isVertical() && viewport.overflowY(content) > 0.5f)
                || (axis.isHorizontal() && viewport.overflowX(content) > 0.5f);
    }

    /// While the bars are fading or a glide is under way; the idle frame loop
    /// would otherwise paint them once at whatever opacity it caught and stop.
    @Override
    public boolean isAnimating() {
        return fade.isAnimating() || glide.isAnimating();
    }

    /// The caller's height, when it gave one — see [Scroll#height(double)].
    ///
    /// Written after the cascade for the reason the clip is: it is a number no
    /// stylesheet could have, and a rule that overrode it would uncap a menu the
    /// screen cannot hold.
    @Override
    public ComputedStyle restyle(ComputedStyle resolved) {
        return Double.isNaN(height) ? resolved : resolved.height(Length.points((float) height));
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        // The only place a widget is handed a clock, and therefore the only place
        // "when did this move" can be answered.
        // Banked for `onPointer`, which has no context to ask. Only when it
        // moved: the callback sets state, and a `setState` every frame would be
        // a rebuild every frame.
        var declared = context.length(LINE_TOKEN, LINE);
        if (declared != line) {
            onLine.accept(declared);
        }
        // Banked for `children()`, which has no context, and only when it changed.
        var reserved = context.length(GUTTER_TOKEN, 0);
        if (reserved != gutter) {
            onGutter.accept(reserved);
        }
        fade.stamp(context.nowMillis());
        glide.stamp(context.nowMillis(), context.reducedMotion());
        // A reserved gutter is always drawn: a classic bar does not fade.
        var opacity = gutter > 0 ? 1 : fade.opacity();
        return Box.of()
                .children(fadeBars(glided(boxes), opacity).toArray(Box[]::new))
                .style(style)
                // Along the axis, and this is load-bearing rather than tidy. A
                // horizontal viewport laid out as a column would **stretch** its
                // content to the viewport's width, so the content's measured
                // width would equal the viewport's, the overflow would be zero
                // and nothing would ever scroll -- while the tabs inside it
                // spilled out of a box that claimed to fit them.
                .direction(axis == ScrollAxis.HORIZONTAL ? FlexDirection.ROW : FlexDirection.COLUMN)
                // The one property a stylesheet must not be able to take back.
                // Yoga reads it for sizing -- a child may exceed this box without
                // it growing -- and the painter reads it as a clip.
                .overflow(Overflow.HIDDEN);
    }

    /// The children with the content drawn where a glide has got to, or as they
    /// were when nothing is gliding. The content is the first box, and
    /// its translation is replaced rather than added to, because what the
    /// cascade put there is the glide's target.
    private List<Box> glided(List<Box> boxes) {
        if (!glide.isAnimating() || boxes.isEmpty()) {
            return boxes;
        }
        var x = glide.shownX(offsetX);
        var y = glide.shownY(offsetY);
        var out = new java.util.ArrayList<Box>(boxes);
        out.set(
                0,
                boxes.getFirst()
                        .transform(Transform.of(
                                new Transform.Function.Translate(Transform.Length.px(-x), Transform.Length.px(-y)))));
        return out;
    }

    /// The children with the bars faded to `opacity` and the content left alone.
    ///
    /// Applied to the boxes rather than through the cascade because the opacity
    /// is a function of the clock and no selector can express *when* — the same
    /// reason `spinner` draws itself rather than declaring a transition.
    private List<Box> fadeBars(List<Box> boxes, double opacity) {
        if (opacity >= 1) {
            return boxes;
        }
        var out = new java.util.ArrayList<Box>(boxes.size());
        for (var i = 0; i < boxes.size(); i++) {
            // The first child is the content; every one after it is a bar.
            out.add(i == 0 ? boxes.get(i) : boxes.get(i).opacity(opacity));
        }
        return out;
    }

    @Override
    public void onPointer(PointerEvent event) {
        if (event.kind() != PointerEvent.Kind.WHEEL) {
            return;
        }
        // The fraction, not the detents: this is a distance, and a trackpad's
        // eighths are what stop it moving in jerks. Times three,
        // because a detent is a notch and a notch is three lines --
        // see [#LINES_PER_NOTCH].
        var notch = line * LINES_PER_NOTCH;
        var moved = scrollBy(event.deltaX() * notch, event.deltaY() * notch, event.bounds(), event.part());
        if (moved) {
            event.consume();
        }
    }

    @Override
    public void onKey(KeyEvent event) {
        if (event.kind() != KeyEvent.Kind.PRESSED) {
            return;
        }
        var viewport = event.bounds();
        var content = event.part();
        var page = Math.max(line, viewport.height() - PAGE_OVERLAP);
        var moved = switch (event.key()) {
            case PAGE_DOWN -> scrollBy(0, page, viewport, content);
            case PAGE_UP -> scrollBy(0, -page, viewport, content);
            case DOWN -> scrollBy(0, line, viewport, content);
            case UP -> scrollBy(0, -line, viewport, content);
            case RIGHT -> scrollBy(line, 0, viewport, content);
            case LEFT -> scrollBy(-line, 0, viewport, content);
            // Absolute rather than a large relative move, so Home reaches the top
            // of a document of any length in one press.
            case HOME -> scrollTo(0, 0, viewport, content);
            case END -> scrollTo(viewport.overflowX(content), viewport.overflowY(content), viewport, content);
            default -> false;
        };
        if (moved) {
            event.consume();
        }
    }

    /// Asks for a move of `dx`, `dy` from where it is now.
    private boolean scrollBy(double dx, double dy, Extent viewport, Extent content) {
        return scrollTo(offsetX + dx, offsetY + dy, viewport, content);
    }

    /// Asks for an absolute offset, clamped to what there is to show.
    ///
    /// **Hard edges, no overscroll bounce**, which is what the clamp is: there
    /// is no state for "past the end" because nothing may be there.
    ///
    /// Returns whether anything actually moved — which is what the caller turns
    /// into consuming the event, and therefore what decides whether an ancestor
    /// scroller gets a turn.
    private boolean scrollTo(double x, double y, Extent viewport, Extent content) {
        var wantX = axis.isHorizontal() ? clamp(x, viewport.overflowX(content)) : offsetX;
        var wantY = axis.isVertical() ? clamp(y, viewport.overflowY(content)) : offsetY;
        if (wantX == offsetX && wantY == offsetY) {
            return false;
        }
        onScroll.moveTo(wantX, wantY);
        return true;
    }

    private static double clamp(double value, double max) {
        return value < 0 ? 0 : value > max ? max : value;
    }

    @Override
    public Role role() {
        return Role.SCROLL_VIEW;
    }

    /// No name of its own: a viewport is named by whatever it is showing.
    @Override
    public @Nullable String accessibleName() {
        return null;
    }
}
