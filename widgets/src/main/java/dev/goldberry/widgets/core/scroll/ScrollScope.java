package dev.goldberry.widgets.core.scroll;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;

/// The viewport a widget is inside, found by walking up from the widget itself.
///
/// [ScrollController] is the handle an *owner* holds: created above a `scroll`,
/// handed down into it, and used by whoever wired it. This is the other
/// direction, and the one a caller has when all it holds is the target — a
/// `tour`, which names a widget by id and has to scroll it into view without
/// knowing anything about the tree around it:
///
/// ```java
/// host.anchor(targetId)
///     .filter(region -> region.owner() instanceof Element)
///     .flatMap(region -> ScrollScope.enclosing((Element) region.owner()))
///     .ifPresent(scope -> scope.reveal(region.painted(), clip));
/// ```
///
/// ## How the walk starts from the target
///
/// [dev.goldberry.widget.BuildContext#findAncestorState] walks up from an
/// element, and an [Element] *is* a `BuildContext`, so the walk starts wherever
/// the caller points it: a hit-test region already carries the element it was
/// painted for, and from there the nearest viewport's state is a walk up the
/// tree.
///
/// ## The nearest one, and only the nearest one
///
/// A target inside nested viewports is revealed in the **innermost** one. That
/// is what a hand-wired [ScrollController] did — an application passes one
/// controller, not a chain — so this is the same behaviour with the wiring
/// removed rather than a new promise. It is also where it stops telling the
/// truth: revealing a row in an inner list can leave that whole list scrolled
/// out of the outer one, and nothing here notices. Walking the rest of the way
/// needs each viewport's own painted rectangle, which only the router holds and
/// only for nodes it has regions for.
public final class ScrollScope {

    private final ScrollState viewport;

    private ScrollScope(ScrollState viewport) {
        this.viewport = viewport;
    }

    /// The nearest `scroll` enclosing `target`, or empty when it is in none.
    ///
    /// Empty is an ordinary answer and not a failure: a tour describes plenty
    /// of targets that sit in no viewport at all, and a caller that treated this
    /// as an error would have to special-case the common shape.
    ///
    /// **The walk starts at the target's parent**, and a `scroll` named by its
    /// own `id` nevertheless answers with *itself*. Those are not in tension: an
    /// `id` written on a `scroll` lands on the
    /// [ScrollViewport][dev.goldberry.widgets.core.scroll.viewport.ScrollViewport] the widget
    /// builds — `scroll` as a CSS type is that node, not the stateful one above
    /// it — so the first parent of the element anybody can name **is** the
    /// viewport's own state. A tour stop naming a viewport therefore reveals the
    /// viewport inside itself, which costs one lookup and moves nothing.
    public static Optional<ScrollScope> enclosing(@Nullable Element target) {
        return enclosing((BuildContext) target);
    }

    /// The nearest `scroll` enclosing the widget `context` belongs to, or empty
    /// when it is in none or when `context` is null.
    ///
    /// The form a widget's own state reaches for, since what it holds is its
    /// [BuildContext] rather than an element.
    public static Optional<ScrollScope> enclosing(@Nullable BuildContext context) {
        if (context == null) {
            return Optional.empty();
        }
        return context.findAncestorState(ScrollState.class).map(ScrollScope::new);
    }

    /// Whether the enclosing viewport keeps its reader's line itself when the
    /// content above it changes height — [Scroll#preservesOnPrepend()].
    ///
    /// What a widget that corrects for its own changes asks first: a viewport
    /// that preserves has already measured the move, and a second correction
    /// would count it twice.
    public boolean preservesOnPrepend() {
        return viewport.preservesOnPrepend();
    }

    /// Moves the offset by `dx`, `dy` **without moving what is on screen** —
    /// content above the reader's line came out taller or shorter than it was
    /// counted, and the offset follows it by exactly as much.
    ///
    /// Neither a [#nudge] nor a [ScrollController#scrollBy]: nothing glides, the
    /// bars stay asleep and the controller hears no move the user made, because
    /// the user made none. An `END` viewport that is at its end ignores it, since
    /// staying at the end has already put it where the content now ends.
    public void shift(double dx, double dy) {
        viewport.shiftBy(dx, dy);
    }

    /// Which way the enclosing viewport moves.
    public ScrollAxis axis() {
        return viewport.axis();
    }

    /// Scrolls the least it can to bring `self` inside `clip`, on both axes.
    ///
    /// The same two rectangles [ScrollController#reveal] takes and the same
    /// arithmetic behind them — [ScrollState]'s, so that a reveal means one thing
    /// however it was reached.
    public void reveal(LogicalRect self, LogicalRect clip) {
        reveal(self, clip, ScrollAxis.BOTH);
    }

    /// The same, moving only along `axes`.
    public void reveal(LogicalRect self, LogicalRect clip, ScrollAxis axes) {
        viewport.reveal(self, clip, axes);
    }

    /// Moves by `dx`, `dy` **at once**, clamped to what there is to show — what a
    /// drag held at the edge asks for, once a frame ([EdgeScroll]).
    ///
    /// Not a [ScrollController#scrollBy], which glides: that is a programmatic move,
    /// and a glide 240 ms long restarted on every frame of a drag would never arrive
    /// anywhere. This is direct input, the wheel's route — it stops a glide, wakes the
    /// bars and moves only along the viewport's own [#axis()].
    ///
    /// @return whether anything moved; false at the end
    public boolean nudge(double dx, double dy) {
        return viewport.nudge(dx, dy);
    }
}
