package dev.goldberry.bind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import dev.goldberry.bind.runtime.FieldListeners;

class SubscriptionTest {

    private record Listener(String name, List<String> calls) implements Consumer<Object>, Runnable {
        @Override
        public void accept(Object value) {
            calls.add(name + " " + value);
        }

        @Override
        public void run() {
            calls.add(name);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Listener;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    @Test
    void closingAnEqualListenerKeepsTheOriginalRegistration() {
        var calls = new ArrayList<String>();
        var first = new Listener("first", calls);
        var second = new Listener("second", calls);
        var property = Property.of("old");
        var fields = new FieldListeners(1);
        property.subscribe(first);
        fields.subscribe(0, first);
        fields.onRestyle(first);
        fields.onRepaint(first);
        for (var subscription : List.of(
                property.subscribe(second),
                fields.subscribe(0, second),
                fields.onRestyle(second),
                fields.onRepaint(second))) {
            subscription.close();
            subscription.close();
        }

        property.set("new");
        fields.restyled();
        fields.fire(0, "value");
        fields.repainted();
        assertEquals(List.of("first new", "first", "first value", "first"), calls);
    }

    @Test
    void nestedNotificationsKeepTheListenersPresentAtTheWrite() {
        var fields = new FieldListeners(1);
        var seen = new ArrayList<Object>();
        fields.subscribe(0, value -> {
            if ("outer".equals(value)) {
                try (var _ = fields.subscribe(0, seen::add)) {
                    fields.fire(0, "inner");
                }
            }
        });
        fields.subscribe(0, seen::add);
        fields.fire(0, "outer");
        fields.fire(0, "later");
        assertEquals(List.of("outer", "inner", "inner", "later"), seen);
    }

    @Test
    void failureDiscardsQueuedDeliveriesAndLeavesTheNextChangeUsable() {
        var fields = new FieldListeners(1);
        var seen = new ArrayList<Object>();
        fields.subscribe(0, value -> {
            if ("outer".equals(value)) {
                fields.fire(0, "inner");
                throw new IllegalStateException();
            }
        });
        fields.subscribe(0, seen::add);
        assertThrows(IllegalStateException.class, () -> fields.fire(0, "outer"));
        fields.fire(0, "later");
        assertEquals(List.of("later"), seen);
    }
}
