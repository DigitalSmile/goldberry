package dev.goldberry.example.ui.gallery.cards;

import java.util.List;
import java.util.Set;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.text.Text;

/// A screen's heading: the one widget in this application that exists so a
/// stylesheet has a **type** to select on.
///
/// Use the `section-header` type selector to style headings by their
/// placement, such as a heading inside an affixed section. The heading's
/// label is a child [Text].
///
/// Read more: [Writing a widget](https://goldberry.dev/docs/guide/writing-a-widget.html).
public record SectionHeader(String title) implements Widget.Leaf, Styled, Paints {

    @Override
    public String cssType() {
        return "section-header";
    }

    @Override
    public Set<String> classes() {
        return Set.of();
    }

    @Override
    public List<Widget> children() {
        return List.of(new Text(title));
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        return Box.of().style(style).children(children.toArray(Box[]::new)).direction(FlexDirection.ROW);
    }
}
