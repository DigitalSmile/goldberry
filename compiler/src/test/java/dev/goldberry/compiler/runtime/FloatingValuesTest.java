package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/// HotSpot reference for the worker sequence in floating_values_test.c.
class FloatingValuesTest {
    @Test
    void preservesFloatingBitsAndRoundsEachOperation() {
        assertEquals(1, FloatingValues.run(0, 1));
        assertEquals(1, FloatingValues.run(1, 0));
        assertEquals(1, FloatingValues.run(2, 0));
        assertEquals(1, FloatingValues.run(2, 1));
        assertEquals(1, FloatingValues.run(3, 1));
        assertEquals(1, FloatingValues.run(4, 2));
        assertEquals(1, FloatingValues.run(4, 0));
        assertEquals(1, FloatingValues.run(5, 16_777_217));
        assertThrows(ArithmeticException.class, () -> FloatingValues.run(6, 16_777_217));
    }
}
