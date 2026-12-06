package dev.goldberry.widgets.data.dashboard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.i18n.Labels;
import dev.goldberry.i18n.ToolkitLabel;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.layout.FlexDirection;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributed;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.pressable.Pressable;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.markup.Bound;
import dev.goldberry.widgets.markup.Markup;
import dev.goldberry.widgets.markup.Wiring;
import dev.goldberry.widgets.panel.card.Card;
import dev.goldberry.widgets.text.Text;
import dev.goldberry.widgets.text.TextRank;

/// A wrapping dashboard of titled charts. A `chart-dashboard` node can bind
/// to the dashboard an application publishes from its model.
///
/// ```kdl,ignore
/// chart-dashboard bind="dashboard.value"
/// ```
///
/// The application owns the entries, their chart data, the editor, and any
/// persistence. Publish a new dashboard when these entries change. Keep an
/// entry's ID when editing or moving it so its chart can keep its element.
/// Actions run on the UI thread, and the dashboard displays only the actions
/// the application supplies. With no charts it displays an empty message.
///
/// @param charts     the entries, displayed in their given order
/// @param onAdd      called when the user asks to add a chart, or null
/// @param onEdit     called with the ID of the chart to edit, or null
/// @param onRemove   called with the ID of the chart to remove, or null
/// @param attributes the dashboard's common widget attributes
///
/// Read more: [Charts](https://goldberry.dev/docs/components/charts.html#what-the-five-share).
@Markup("chart-dashboard")
public record ChartDashboard(
        List<Entry> charts,
        @Nullable Runnable onAdd,
        @Nullable Consumer<String> onEdit,
        @Nullable Consumer<String> onRemove,
        Attributes attributes)
        implements Widget.Leaf, Attributed<ChartDashboard>, Styled, Paints, Semantics {

    /// A named dashboard entry. The chart may be composed with other widgets.
    ///
    /// @param id    a nonblank key unique within the dashboard
    /// @param title the nonblank label of this chart
    /// @param chart the widget to display in the card
    public record Entry(String id, String title, Widget chart) {
        public Entry {
            if (id.isBlank() || title.isBlank()) {
                throw new IllegalArgumentException("a dashboard chart needs a nonblank id and title");
            }
            Objects.requireNonNull(chart, "chart");
        }
    }

    public ChartDashboard {
        charts = List.copyOf(charts);
        Objects.requireNonNull(attributes, "attributes");
        var ids = new HashSet<String>();
        for (var entry : charts) {
            if (!ids.add(entry.id())) {
                throw new IllegalArgumentException("duplicate dashboard chart id: " + entry.id());
            }
        }
    }

    /// A read-only dashboard.
    public ChartDashboard(List<Entry> charts) {
        this(charts, null, null, null);
    }

    /// A dashboard with the supplied customization actions.
    public ChartDashboard(
            List<Entry> charts,
            @Nullable Runnable onAdd,
            @Nullable Consumer<String> onEdit,
            @Nullable Consumer<String> onRemove) {
        this(charts, onAdd, onEdit, onRemove, Attributes.NONE);
    }

    @Override
    public ChartDashboard withAttributes(Attributes value) {
        return new ChartDashboard(charts, onAdd, onEdit, onRemove, value);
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
    public String cssType() {
        return "chart-dashboard";
    }

    @Override
    public Role role() {
        return Role.GROUP;
    }

    @Override
    public String accessibleName() {
        return Objects.requireNonNullElseGet(attributes.name(), () -> Labels.text(ToolkitLabel.CHART_DASHBOARD));
    }

    @Override
    public List<Widget> children() {
        Widget content = charts.isEmpty()
                ? new Text(Labels.text(ToolkitLabel.NO_CHARTS)).style(TextRank.CAPTION)
                : new Row(
                        charts.stream().<Widget>map(this::card).toList(),
                        Attributes.NONE.key("chart-dashboard-cards").classes("chart-dashboard-cards"));
        if (onAdd == null) {
            return List.of(content);
        }
        var add = new Button(Labels.text(ToolkitLabel.ADD_CHART), onAdd)
                .withAttributes(Attributes.NONE.classes("chart-dashboard-add").key(ToolkitLabel.ADD_CHART));
        return List.of(add, content);
    }

    private Card card(Entry entry) {
        var header = new ArrayList<Widget>(3);
        header.add(new Text(entry.title(), Attributes.NONE.classes("chart-dashboard-title")).style(TextRank.HEADING));
        if (onEdit != null) {
            header.add(action(
                    entry, ToolkitLabel.EDIT_CHART, ToolkitLabel.EDIT_NAMED_CHART, "chart-dashboard-edit", onEdit));
        }
        if (onRemove != null) {
            header.add(action(
                    entry,
                    ToolkitLabel.REMOVE_CHART,
                    ToolkitLabel.REMOVE_NAMED_CHART,
                    "chart-dashboard-remove",
                    onRemove));
        }
        return new Card(
                List.of(new Row(header, Attributes.NONE.classes("chart-dashboard-header")), entry.chart()),
                Attributes.NONE.key(entry.id()).classes("chart-dashboard-card"));
    }

    private static Pressable action(
            Entry entry, ToolkitLabel label, ToolkitLabel named, String cssClass, Consumer<String> handler) {
        return new Pressable(
                        Labels.text(named).replace("{0}", entry.title()),
                        () -> handler.accept(entry.id()),
                        new Text(Labels.text(label)))
                .withAttributes(Attributes.NONE.key(label).classes(cssClass));
    }

    @Override
    public Box render(ComputedStyle style, List<Box> boxes, Context context) {
        return Box.of().children(boxes.toArray(Box[]::new)).style(style).direction(FlexDirection.COLUMN);
    }

    /// Builds a `chart-dashboard` that follows the dashboard value named by
    /// `bind`. With no binding, builds an empty read-only dashboard.
    @SuppressWarnings("unused")
    public static Widget inflate(KdlNode node, List<Widget> children, Wiring wiring) {
        var source = wiring.bound(node);
        var attributes = Attributes.of(node);
        return source == null
                ? new ChartDashboard(List.of()).withAttributes(attributes)
                : new Bound(source, ChartDashboard.class, attributes);
    }
}
