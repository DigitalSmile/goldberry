package dev.goldberry.widgets.panel.card;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;

/// A contained group of related content.
///
/// ```kdl
/// card {
///     text class="title" "Disk usage"
///     text "72% of 500 GB"
/// }
/// ```
///
/// ```java
/// new Card(new Text("Disk usage"), new Text("72% of 500 GB"));
/// ```
///
/// The stock stylesheet uses a quiet edge and no resting shadow. For a card
/// with a click handler, `class="interactive"` adds an accent edge and a level
/// one shadow on hover. The class alone adds no behavior.
///
/// A card carries no title: that is `group-box`'s. It has no accessible name of
/// its own either, which would arrive with the accessibility bridge along with
/// every other widget's, and that bridge is on hold.
///
/// Read more: [Panels](https://goldberry.dev/docs/components/panels.html#card).
@Markup("card")
public record Card(List<Widget> children, Attributes attributes)
        implements Widget.Leaf, Styled, Paints, Attributed<Card> {

    public Card(Widget... kids) {
        this(List.of(kids), Attributes.NONE);
    }

    /// Written out so that the parameters taking null for a default can say so.
    public Card(@Nullable List<Widget> children, @Nullable Attributes attributes) {
        children = List.copyOf(children == null ? List.of() : children);
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.children = children;
        this.attributes = attributes;
    }

    @Override
    public String cssType() {
        return "card";
    }

    @Override
    public Card withAttributes(Attributes value) {
        return new Card(children, value);
    }

    @Override
    public List<Widget> children() {
        return children;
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
    public @Nullable Object key() {
        return attributes.key();
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        return Box.of().style(style).children(boxes.toArray(Box[]::new));
    }

    /// Builds a `card` from markup.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        return new Card(children, Attributes.of(node));
    }
}
