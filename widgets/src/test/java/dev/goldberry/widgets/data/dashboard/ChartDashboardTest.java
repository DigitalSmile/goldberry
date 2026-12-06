package dev.goldberry.widgets.data.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Property;
import dev.goldberry.bind.registry.ActionRegistry;
import dev.goldberry.bind.registry.BindingRegistry;
import dev.goldberry.css.Theme;
import dev.goldberry.input.hit.HitTest.Region;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Icons;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.data.Series;
import dev.goldberry.widgets.data.dashboard.ChartDashboard.Entry;
import dev.goldberry.widgets.data.linechart.LineChart;
import dev.goldberry.widgets.markup.Wiring;
import dev.goldberry.widgets.text.Text;

class ChartDashboardTest {

    @Test
    void namedActionsWorkFromTheKeyboardAndPointer() {
        RendererRequirement.enforce();
        var actions = new ArrayList<String>();
        var dashboard = new ChartDashboard(
                List.of(entry("sales", "Sales"), entry("orders", "Orders")),
                () -> actions.add("add"),
                id -> actions.add("edit " + id),
                id -> actions.add("remove " + id));

        try (var session = Offscreen.of(720, 480)
                .stylesheets(Controls.stylesheets(Theme.NORD_DARK))
                .session(dashboard)) {
            assertTrue(session.byRole(Role.GROUP, "Chart dashboard").isPresent());
            var add = session.byRole(Role.BUTTON, "Add chart").orElseThrow();
            var edit = session.byRole(Role.BUTTON, "Edit Sales").orElseThrow();
            var remove = session.byRole(Role.BUTTON, "Remove Orders").orElseThrow();

            session.key(Key.TAB);
            assertSame(add, session.focused().orElseThrow());
            session.key(Key.ENTER).key(Key.TAB);
            assertSame(edit, session.focused().orElseThrow());
            session.key(Key.SPACE);
            session.click(remove);

            assertEquals(List.of("add", "edit sales", "remove orders"), actions);
        }
    }

    @Test
    void plotsKeepTheirHeightWhenCardsWrap() {
        RendererRequirement.enforce();
        var dashboard = new ChartDashboard(List.of(
                new Entry("sales", "Sales", new LineChart(List.of(Series.of("Sales", 1, 3, 5)))),
                new Entry("orders", "Orders", new LineChart(List.of(Series.of("Orders", 8, 4, 6))))));

        for (var theme : List.of(Theme.NORD_DARK, Theme.NORD_LIGHT)) {
            var wide = plotBounds(dashboard, 900, theme);
            assertEquals(wide.getFirst().top(), wide.getLast().top(), 0.5f);
            assertTrue(wide.getFirst().right() <= wide.getLast().left());

            var narrow = plotBounds(dashboard, 500, theme);
            assertEquals(narrow.getFirst().left(), narrow.getLast().left(), 0.5f);
            assertTrue(narrow.getFirst().bottom() <= narrow.getLast().top());
        }
    }

    @Test
    void markupFollowsTheModelAndKeepsTheSurvivingChart() {
        var sales = entry("sales", "Sales");
        var orders = entry("orders", "Orders");
        var value = Property.of(new ChartDashboard(List.of(sales, orders), null, null, null));
        var bindings = BindingRegistry.strict();
        bindings.bind("dashboard.value", value);
        var wiring = new Wiring(ActionRegistry.strict(), Icons.none(), bindings);
        var widget = Widgets.inflater(wiring).inflate(KdlParser.parse("""
                chart-dashboard bind="dashboard.value" id="charts"
                """).getFirst());
        var tree = new ElementTree(widget);
        assertTrue(subtree(tree.root()).anyMatch(element -> "charts".equals(element.id())));
        var before = subtree(tree.root())
                .filter(element -> element.widget().equals(orders.chart()))
                .findFirst()
                .orElseThrow();

        value.set(new ChartDashboard(
                List.of(new Entry("orders", "Updated orders", orders.chart()), entry("profit", "Profit")),
                () -> {},
                null,
                null));
        tree.flush();

        assertSame(
                before,
                subtree(tree.root())
                        .filter(element -> element.widget().equals(orders.chart()))
                        .findFirst()
                        .orElseThrow());
        assertFalse(subtree(tree.root()).anyMatch(element -> element.widget().equals(sales.chart())));
        assertTrue(subtree(tree.root())
                .anyMatch(element -> element.widget() instanceof Text heading
                        && heading.content().equals("Updated orders")));
    }

    @Test
    void missingActionsKeepTheChartsReadOnly() {
        var chart = entry("sales", "Sales");
        var root = new ElementTree(new ChartDashboard(List.of(chart))).root();
        assertTrue(subtree(root).anyMatch(element -> element.widget().equals(chart.chart())));
        assertFalse(subtree(root).anyMatch(ChartDashboardTest::isButton));

        var empty =
                Widgets.inflater().inflate(KdlParser.parse("chart-dashboard").getFirst());
        assertTrue(
                empty instanceof ChartDashboard dashboard && dashboard.charts().isEmpty());
        var emptyRoot = new ElementTree(empty).root();
        assertFalse(subtree(emptyRoot).anyMatch(ChartDashboardTest::isButton));
        assertTrue(subtree(emptyRoot)
                .anyMatch(element -> element.widget() instanceof Text message
                        && message.content().equals("No charts yet")));
    }

    @Test
    void entriesRequireUniqueIdsAndNonblankTitles() {
        var chart = entry("sales", "Sales");
        assertThrows(
                IllegalArgumentException.class, () -> new ChartDashboard(List.of(chart, entry("sales", "Orders"))));
        assertThrows(IllegalArgumentException.class, () -> new Entry(" ", "Sales", Widget.nothing()));
        assertThrows(IllegalArgumentException.class, () -> new Entry("sales", " ", Widget.nothing()));
    }

    private static Entry entry(String id, String title) {
        return new Entry(id, title, new Text(id + " readings"));
    }

    private static List<LogicalRect> plotBounds(ChartDashboard dashboard, int width, Theme theme) {
        try (var session = Offscreen.of(width, 600)
                .stylesheets(Controls.stylesheets(theme))
                .session(dashboard)) {
            var plots = session.regions().stream()
                    .filter(region -> region.owner() instanceof Element element
                            && element.widget() instanceof Styled styled
                            && styled.cssType().equals("chart-plot"))
                    .map(Region::painted)
                    .toList();
            assertEquals(2, plots.size());
            assertTrue(
                    plots.stream().allMatch(plot -> plot.height() >= 150),
                    () -> "plot bounds at " + width + ": " + plots);
            return plots;
        }
    }

    private static Stream<Element> subtree(Element element) {
        return Stream.concat(Stream.of(element), element.children().stream().flatMap(ChartDashboardTest::subtree));
    }

    private static boolean isButton(Element element) {
        return element.widget() instanceof Semantics semantics && semantics.role() == Role.BUTTON;
    }
}
