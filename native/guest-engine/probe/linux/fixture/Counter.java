package dev.goldberry.counter;

import dev.goldberry.bind.Property;

final class Counter {
    static void main() {
        var count = Property.of(0);
        count.set(count.get() + 1);
        if (count.get() != 1) {
            throw new AssertionError(count.get());
        }
        System.out.println("Goldberry counter = " + count.get());
    }
}
