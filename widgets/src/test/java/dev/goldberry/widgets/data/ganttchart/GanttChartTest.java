package dev.goldberry.widgets.data.ganttchart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;

class GanttChartTest {

    private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void markupPreservesTaskOrderAndOptionalProgress() {
        var node = KdlParser.parse("""
                gantt-chart {
                    gantt-task "Design" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z" progress=0.5
                    gantt-task "Review" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z"
                }
                """).getFirst();
        var gantt = assertInstanceOf(GanttChart.class, Widgets.inflater().inflate(node));

        assertEquals(ZoneOffset.UTC, gantt.zone());
        assertEquals(
                List.of(new GanttTask("Design", START, END, 0.5), new GanttTask("Review", START, END)), gantt.tasks());
    }

    @Test
    void validatesTimeRangeAndProgress() {
        assertThrows(IllegalArgumentException.class, () -> new GanttTask("Design", END, START));
        assertThrows(IllegalArgumentException.class, () -> new GanttTask("Design", START, END, -0.01));
        assertThrows(IllegalArgumentException.class, () -> new GanttTask("Design", START, END, 1.01));
        assertThrows(IllegalArgumentException.class, () -> new GanttTask("Design", START, END, Double.NaN));
        assertEquals(OptionalDouble.of(0), new GanttTask("Design", START, END, 0).progress());
        assertEquals(OptionalDouble.of(1), new GanttTask("Design", START, END, 1).progress());
    }

    @Test
    void pointerAndKeyboardReadATaskAndItsProgress() {
        RendererRequirement.enforce();
        var gantt =
                new GanttChart(List.of(new GanttTask("Design", START, END, 0.5), new GanttTask("Review", START, END)));
        var styles = new ArrayList<>(Controls.stylesheets(Theme.NORD_LIGHT));
        styles.add(Stylesheet.parse(CascadeLayer.APPLICATION, """
                gantt-chart { height: 150px; font-size: 13px; line-height: 16px }
                """));
        try (var session = Offscreen.of(640, 220).stylesheets(styles).session(gantt)) {
            // The interval hit rectangles are captured by the painter, after layout.
            var _ = session.frame();
            var figure = session.byRole(Role.FIGURE, "Gantt chart").orElseThrow();
            var bounds = session.regions().stream()
                    .filter(region -> region.owner() == figure)
                    .findFirst()
                    .orElseThrow()
                    .painted();
            session.hover(bounds.left() + bounds.width() * 0.6f, bounds.top() + 73);
            assertTrue(session.byRole(
                            Role.FIGURE, "Gantt chart: Design · 50%, 2026-12-01T09:00:00Z – 2026-12-01T10:00:00Z")
                    .isPresent());

            session.key(Key.TAB).key(Key.END);
            assertTrue(session.byRole(Role.FIGURE, "Gantt chart: Review, 2026-12-01T09:00:00Z – 2026-12-01T10:00:00Z")
                    .isPresent());
            session.key(Key.ESCAPE);
            assertTrue(session.byRole(Role.FIGURE, "Gantt chart").isPresent());
        }
    }
}
