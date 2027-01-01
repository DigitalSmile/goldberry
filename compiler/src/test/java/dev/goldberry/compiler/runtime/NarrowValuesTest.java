package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/// HotSpot reference for the worker sequence in narrow_values_test.c.
class NarrowValuesTest {
    @Test
    void keepsNarrowValuesAcrossCallsFieldsAndCopies() {
        for (int x : new int[]{-128, 0x17fff, 0x1807f, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            assertEquals(1, NarrowValues.run(0, x));
            assertEquals(1, NarrowValues.run(1, x));
            assertEquals(1, NarrowValues.run(2, x));
        }
        assertEquals(1, NarrowValues.run(3, 0));
        assertEquals(1, NarrowValues.run(3, 1));
    }
}
