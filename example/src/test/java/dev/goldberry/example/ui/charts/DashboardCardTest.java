package dev.goldberry.example.ui.charts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.example.ShowcaseStyles;
import dev.goldberry.input.key.Key;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.data.areachart.AreaChart;
import dev.goldberry.widgets.data.bulletchart.BulletChart;
import dev.goldberry.widgets.data.dashboard.ChartDashboard;
import dev.goldberry.widgets.data.ganttchart.GanttChart;
import dev.goldberry.widgets.data.sparkline.Sparkline;
import dev.goldberry.widgets.data.statetimeline.StateTimeline;
import dev.goldberry.widgets.data.waterfallchart.WaterfallChart;

class DashboardCardTest {

    @Test
    void addsEditsCancelsAndRemovesCharts() {
        RendererRequirement.enforce();
        var sheets = new ArrayList<>(Controls.stylesheets(Theme.NORD_DARK));
        sheets.addAll(ShowcaseStyles.sheets());

        try (var session = Offscreen.of(900, 850).stylesheets(sheets).session(new DashboardCard())) {
            var initial = entries(session).getFirst();
            var dashboard = session.byId(DashboardCard.DASHBOARD_ID).orElseThrow();

            openEditorFromKeyboard(session, "Add chart");
            assertSame(dashboard, session.byId(DashboardCard.DASHBOARD_ID).orElseThrow());
            assertTrue(((Button) session.byId("dashboard-save").orElseThrow().widget()).isDisabled());
            session.type(" Provisions ");
            session.click("dashboard-type-AREA").click("dashboard-save");

            assertEquals(initial, entries(session).getFirst());
            var added = entries(session).getLast();
            assertEquals("Provisions", added.title());
            assertInstanceOf(AreaChart.class, added.chart());

            openEditorFromKeyboard(session, "Edit Provisions");
            session.key("Primary+A").type("Draft");
            session.click("dashboard-type-SPARKLINE").click("dashboard-cancel");
            assertEquals(added, entries(session).getLast());

            press(session, "Edit Provisions");
            session.key("Primary+A").type("Safety");
            session.click("dashboard-type-SPARKLINE").click("dashboard-save");
            var edited = entries(session).getLast();
            assertEquals(added.id(), edited.id());
            assertEquals("Safety", edited.title());
            assertInstanceOf(Sparkline.class, edited.chart());

            press(session, "Remove Safety");
            assertEquals(List.of(initial), entries(session));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void editsAnEntryToEachNewChartType(boolean dark) {
        RendererRequirement.enforce();
        var sheets = new ArrayList<>(Controls.stylesheets(dark ? Theme.NORD_DARK : Theme.NORD_LIGHT));
        sheets.addAll(ShowcaseStyles.sheets());
        var chartTypes = Map.of(
                "WATERFALL", WaterfallChart.class,
                "BULLET", BulletChart.class,
                "STATE_TIMELINE", StateTimeline.class,
                "GANTT", GanttChart.class);

        try (var session = Offscreen.of(900, 850).stylesheets(sheets).session(new DashboardCard())) {
            var initial = entries(session).getFirst();
            for (var option : chartTypes.entrySet()) {
                press(session, "Edit " + initial.title());
                session.click("dashboard-type-" + option.getKey()).click("dashboard-save");
                var edited = entries(session).getFirst();
                assertEquals(initial.id(), edited.id());
                assertInstanceOf(option.getValue(), edited.chart());
                var _ = session.frame();
                var button =
                        session.byRole(Role.BUTTON, "Edit " + initial.title()).orElseThrow();
                var figure = session.byRole(Role.FIGURE).getFirst();
                var buttonBounds = bounds(session, button);
                var figureBounds = bounds(session, figure);
                assertTrue(
                        buttonBounds.bottom() <= figureBounds.top(),
                        () -> option.getKey() + " has Edit at " + buttonBounds + " and its plot at " + figureBounds);
            }
        }
    }

    private static LogicalRect bounds(Session session, Element element) {
        return session.regions().stream()
                .filter(region -> region.owner() == element)
                .findFirst()
                .orElseThrow()
                .painted();
    }

    private static List<ChartDashboard.Entry> entries(Session session) {
        return ((ChartDashboard)
                        session.byId(DashboardCard.DASHBOARD_ID).orElseThrow().widget())
                .charts();
    }

    private static void press(Session session, String name) {
        session.click(session.byRole(Role.BUTTON, name).orElseThrow());
    }

    private static void openEditorFromKeyboard(Session session, String name) {
        session.router().focus(session.byRole(Role.BUTTON, name).orElseThrow(), true);
        session.key(Key.ENTER);
        assertEquals(
                session.byId(DashboardCard.TITLE_ID).orElseThrow(),
                session.focused().orElseThrow());
    }
}
