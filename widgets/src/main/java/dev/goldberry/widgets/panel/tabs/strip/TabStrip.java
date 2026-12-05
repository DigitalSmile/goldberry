package dev.goldberry.widgets.panel.tabs.strip;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.panel.tabs.Tabs;

/// What a [Tabs] actually draws: a [TabList] and a [TabPanel].
///
/// [Tabs] is stateful, because arrivals and departures need remembering, and a
/// stateful widget builds other widgets rather than a box. This is the box
/// half, split off unchanged — which is why it keeps `tabs` as its CSS type: the
/// split is an implementation detail of where state lives, and a stylesheet
/// should not have to hear about it.
///
/// @param headers    the tab headers, already wired and phased
/// @param content    the selected tab's content
/// @param attributes the strip's own, so `#views` still selects it
public record TabStrip(
        List<Widget> headers,
        List<Widget> content,
        dev.goldberry.widgets.core.scroll.ScrollController controller,
        dev.goldberry.widgets.core.scroll.ScrollController.Position position,
        Attributes attributes)
        implements Widget.Leaf, Styled, Paints, dev.goldberry.input.handler.Handles {

    /// Written out so that the parameters taking null for a default can say so.
    public TabStrip(
            @Nullable List<Widget> headers,
            @Nullable List<Widget> content,
            dev.goldberry.widgets.core.scroll.ScrollController controller,
            dev.goldberry.widgets.core.scroll.ScrollController.Position position,
            @Nullable Attributes attributes) {
        headers = List.copyOf(headers == null ? List.of() : headers);
        content = List.copyOf(content == null ? List.of() : content);
        attributes = attributes == null ? Attributes.NONE : attributes;
        this.headers = headers;
        this.content = content;
        this.controller = controller;
        this.position = position;
        this.attributes = attributes;
    }

    @Override
    public String cssType() {
        return "tabs";
    }

    @Override
    public @Nullable String id() {
        return attributes.id();
    }

    @Override
    public Set<String> classes() {
        return attributes.classes();
    }

    /// One Tab stop with the arrows roving inside it, and the axis is the
    /// strip's own: a top-placed strip is a row, so `Up` and `Down` belong to
    /// whatever is above it.
    ///
    /// Here rather than on [Tabs] because the scope has to be the node the headers
    /// are *inside*, and that is this one.
    @Override
    public dev.goldberry.input.FocusScope focusScope() {
        return dev.goldberry.input.FocusScope.HORIZONTAL;
    }

    @Override
    public List<Widget> children() {
        return List.of(new TabList(headers, controller, position), new TabPanel(content));
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        return Box.of().style(style).children(children.toArray(Box[]::new));
    }
}
