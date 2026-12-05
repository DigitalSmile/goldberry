package dev.goldberry.widgets.panel.calendar.grid;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.widgets.core.presence.Phase;

class CalendarGridMotionTest {

    @Test
    @DisplayName("the month grid asks for frames only during the cross-fade")
    void framesDuringMonthChange() {
        assertFalse(new CalendarGrid(List.of(), null, null).isAnimating());
        var phase = new Phase(Phase.Kind.ENTERING, CalendarGrid.CROSS_FADE_MILLIS);
        var grid = new CalendarGrid(List.of(), List.of(), phase);

        assertTrue(grid.isAnimating());
        phase.progressAt(0);
        phase.progressAt(CalendarGrid.CROSS_FADE_MILLIS);
        assertFalse(grid.isAnimating());
    }
}
