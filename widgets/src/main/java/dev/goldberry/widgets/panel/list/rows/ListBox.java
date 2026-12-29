package dev.goldberry.widgets.panel.list.rows;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.input.FocusScope;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.panel.list.ListView;

/// The node a stylesheet calls `list`: the column the rows are stacked in.
///
/// [ListView] is stateful and styles nothing, so this carries the CSS type and
/// the `id` and classes the application wrote — the arrangement every stateful
/// widget in this catalog uses.
///
/// [FocusScope#VERTICAL], so the list is one Tab stop from outside. The arrows,
/// `Home`, `End` and the typeahead are the rows' own for [ListRow]'s reason —
/// each needs rows the focused one cannot see — so the scope roves only when a
/// row has declined a key, which a row never does for these.
///
/// Horizontal roving is absent for `menu`'s reason: a list is one column, and
/// `Left` and `Right` are not its to take. Unlike a `tree`, which navigates
/// *with* them, a list simply has nothing to say to either — so an application
/// that puts something horizontal in a row keeps its own keys.
///
/// ## It is [Located][dev.goldberry.input.handler.Located] when it is virtual, and not otherwise
///
/// "Which rows can be seen" is a comparison between where this node was painted
/// and what clips it — two positions no widget can compute, which is exactly what
/// [Located][dev.goldberry.input.handler.Located] exists to hand over. The notification is refused when
/// `onLocated` is null, so a list that builds every row costs the router nothing
/// per frame.
///
/// **This node never moves in answer to it**, which is the rule that makes it
/// terminate: the spacers and the rows always add up to the same total height,
/// because that total is a function of the *model* rather than of the window.
/// So the frame after a window change reports the same rectangle as the frame
/// before it, and the second report changes nothing.
///
/// @param children  the rows, in the model's order, with the spacers around them
/// @param onLocated where the frame put this node and what clips it, or null when
///                  the list is not virtual
public record ListBox(
        List<Widget> children,
        java.util.function.@Nullable BiConsumer<
                        dev.goldberry.render.model.LogicalRect, dev.goldberry.render.model.LogicalRect>
                onLocated,
        Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Handles, dev.goldberry.input.handler.Located {

    /// A nested list's reconciliation key and row focus prefix. Its owner keeps the CSS id.
    public record RowScope(String prefix) {}

    @Override
    public String cssType() {
        return "list";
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
    public FocusScope focusScope() {
        return FocusScope.VERTICAL;
    }

    @Override
    public List<Widget> children() {
        return children;
    }

    @Override
    public void located(dev.goldberry.render.model.LogicalRect self, dev.goldberry.render.model.LogicalRect clip) {

        if (onLocated != null) {
            onLocated.accept(self, clip);
        }
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        return Box.of().style(style).children(boxes.toArray(Box[]::new));
    }

    /// The rows outside the window, as a height and nothing else.
    ///
    /// What makes the arithmetic terminate: a spacer's height is
    /// `rowCount × rowHeight`, or for rows that vary the heights counted for
    /// them, so however the window moves the column adds up to the same total
    /// and the node that was measured does not move.
    ///
    /// Two of them rather than one padded box, because the one above and the one
    /// below answer different questions — how far down the window starts, and how
    /// much is left under it — and a single `padding` could not say both.
    ///
    /// It draws nothing and hits nothing. A stylesheet can still see it, because
    /// every part of every widget is selectable, and this is a part.
    public record ListSpacer(double height) implements Widget.Leaf, Styled, Paints {

        @Override
        public String cssType() {
            return "list-spacer";
        }

        @Override
        public Set<String> classes() {
            return Set.of();
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of()
                    .style(style)
                    .size(dev.goldberry.layout.Length.UNDEFINED, dev.goldberry.layout.Length.points((float) height));
        }
    }
}
