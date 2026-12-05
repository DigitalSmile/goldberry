package dev.goldberry.widgets.panel.list;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import dev.goldberry.widgets.panel.list.measure.MeasuredWindow;

class MeasuredWindowTest {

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
