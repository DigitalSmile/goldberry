package dev.goldberry.widgets.data.statetimeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.input.key.Key;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.data.intervalchart.IntervalChart;
import dev.goldberry.widgets.data.intervalchart.IntervalChart.Mark;

class StateTimelineTest {

    private static final Instant NINE = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant TEN = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant ELEVEN = Instant.parse("2026-12-01T11:00:00Z");

    @Test
    void markupGroupsLanesAndSharesTheColourOfAState() {
        var node = KdlParser.parse("""
                state-timeline zone="Europe/Berlin" {
                    state-interval "Running" lane="Build" start="2026-12-01T10:00:00Z" end="2026-12-01T11:00:00Z"
                    state-interval "Queued" lane="Release" start="2026-12-01T09:00:00Z" end="2026-12-01T11:00:00Z"
                    state-interval "Queued" lane="Build" start="2026-12-01T09:00:00Z" end="2026-12-01T10:00:00Z"
                }
                """).getFirst();
        var widget = assertInstanceOf(StateTimeline.class, Widgets.inflater().inflate(node));
        var chart = assertInstanceOf(
                IntervalChart.class,
                new ElementTree(widget).root().children().getFirst().widget());

        assertEquals(ZoneId.of("Europe/Berlin"), widget.zone());
        assertEquals(List.of("Build", "Release"), chart.rows());
        assertEquals(
                List.of("Queued", "Running", "Queued"),
                chart.marks().stream().map(Mark::label).toList());
        assertEquals(List.of(0, 1, 0), chart.marks().stream().map(Mark::colour).toList());
    }

    @Test
    void intervalsInTheSameLaneCannotOverlap() {
        var queued = new StateInterval("Build", "Queued", NINE, TEN);
        assertThrows(IllegalArgumentException.class, () -> new StateInterval("Build", "Queued", TEN, NINE));
        assertThrows(IllegalArgumentException.class, () -> new StateInterval("Build", "Queued", TEN, TEN));
        assertThrows(
                IllegalArgumentException.class,
                () -> new StateTimeline(List.of(queued, new StateInterval("Build", "Running", NINE, ELEVEN))));

        var separate = new StateInterval("Release", "Running", NINE, ELEVEN);
        var adjacent = new StateInterval("Build", "Running", TEN, ELEVEN);
        assertEquals(
                List.of(queued, separate, adjacent),
                new StateTimeline(List.of(queued, separate, adjacent)).intervals());
    }

    @Test
    void keyboardReadsEachStateInTheRequestedZone() {
        RendererRequirement.enforce();
        var timeline = new StateTimeline(
                List.of(
                        new StateInterval("Build", "Running", TEN, ELEVEN),
                        new StateInterval("Build", "Queued", NINE, TEN)),
                ZoneId.of("Europe/Berlin"));
        try (var session = Offscreen.of(640, 220)
                .stylesheets(Controls.stylesheets(Theme.NORD_DARK))
                .session(timeline)) {
            session.key(Key.TAB).key(Key.HOME);
            assertTrue(session.byRole(
                            Role.FIGURE,
                            "State timeline: Build · Queued, 2026-12-01T10:00:00+01:00 – 2026-12-01T11:00:00+01:00")
                    .isPresent());
            session.key(Key.RIGHT);
            assertTrue(session.byRole(
                            Role.FIGURE,
                            "State timeline: Build · Running, 2026-12-01T11:00:00+01:00 – 2026-12-01T12:00:00+01:00")
                    .isPresent());
            session.key(Key.ESCAPE);
            assertTrue(session.byRole(Role.FIGURE, "State timeline").isPresent());
        }
    }
}
