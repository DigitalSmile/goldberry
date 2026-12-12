package dev.goldberry.widgets.panel.list;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.goldberry.widgets.panel.list.measure.MeasuredWindow;

class MeasuredWindowTest {

    @Test
    void changedHeaderEstimatesMoveEveryUnmeasuredHeaderAboveTheReader() {
        var window = new MeasuredWindow();
        window.sync(List.of("a", "b", "c"), Function.identity(), 20, Function.identity());
        window.jumpTo(2, 60);
        assertEquals(20, window.measuredLead("a", 30));
        assertEquals(100, window.tops()[2]);
        assertEquals(-10, window.measuredLead("b", 20));
        assertEquals(90, window.tops()[2]);
        assertEquals(130, window.tops()[3]);
        assertEquals(0, window.measuredLead("a", 30));
        assertEquals(140, window.tops()[3]);
    }

    @Test
    void sectionLookupsReuseTheBoundariesUntilTheModelChanges() {
        var window = new MeasuredWindow();
        var rows = IntStream.rangeClosed(0, 10_000).boxed().toList();
        var calls = new int[1];
        window.sync(rows, Object::toString, 20, row -> {
            calls[0]++;
            return row < 10_000 ? "a" : "b";
        });
        for (var i = 0; i < 10_000; i++) {
            assertEquals(0, window.sectionStart(i));
            assertEquals(10_000, window.nextSectionStart(i));
        }
        assertEquals(10_000, window.sectionStart(10_000));
        assertEquals(-1, window.nextSectionStart(10_000));
        assertEquals(rows.size(), calls[0]);
        window.sync(rows, Object::toString, 20, null);
        assertEquals(-1, window.nextSectionStart(0));
    }

    @Test
    void forgetsMeasurementsWhenRowsLeaveTheModel() {
        var window = new MeasuredWindow();
        window.sync(List.of("old", "kept"), Function.identity(), 20, Function.identity());
        window.measured("old", 40);
        window.measured("kept", 45);
        window.measuredLead("old", 30);
        window.measuredLead("kept", 25);

        window.sync(List.of("kept"), Function.identity(), 20, Function.identity());
        assertFalse(window.isMeasured("old"));
        assertTrue(window.isMeasured("kept"));

        window.sync(List.of("old", "kept"), Function.identity(), 20, Function.identity());
        assertEquals(25, window.leadOf(0));
        assertEquals(45, window.tops()[1]);
        assertEquals(115, window.tops()[2]);
    }

    @Test
    void usesNewSectionAndIdentityFunctionsWithTheSameItems() {
        var window = new MeasuredWindow();
        var items = List.of("a", "b");
        window.sync(items, Function.identity(), 20, _ -> "one section");
        assertFalse(window.leads(1));

        window.sync(items, Function.identity(), 20, Function.identity());
        assertTrue(window.leads(1));
        assertEquals("b", window.sectionOf(1));

        window.sync(items, name -> "row-" + name, 20, Function.identity());
        assertEquals("row-b", window.id(1));
        assertEquals(-1, window.index("b"));
    }
}
