package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/// HotSpot reference for the native worker's sequence of calls in one application.
class WorkerStateTest {
    @Test
    void observesTheSameValuesHandlersAndInitializationFailures() {
        assertEquals(103, WorkerState.run(0, 3));
        assertEquals(1, WorkerState.run(17, Integer.MIN_VALUE));
        assertEquals(207, WorkerState.run(0, 4));
        assertEquals(42, WorkerState.run(1, 0));
        assertEquals(21, WorkerState.run(1, 2));
        assertEquals(0, WorkerState.run(11, 0));
        assertEquals(77, WorkerState.run(2, 0));
        assertEquals(1, WorkerState.run(11, 0));
        assertEquals(44, WorkerState.run(3, -1));
        assertEquals(33, WorkerState.run(3, 0));
        assertEquals(22, WorkerState.run(3, 2));
        assertEquals(66, WorkerState.run(4, 0));
        assertEquals(7, WorkerState.run(5, 0));
        assertEquals(8, WorkerState.run(5, 0));
        assertThrows(ExceptionInInitializerError.class, () -> WorkerState.run(6, 0));
        assertThrows(NoClassDefFoundError.class, () -> WorkerState.run(6, 0));
        assertThrows(ArithmeticException.class, () -> WorkerState.run(7, 0));
        assertEquals(91, WorkerState.run(9, 0));
        assertThrows(NullPointerException.class, () -> WorkerState.run(10, 0));
        assertEquals(32, WorkerState.run(12, -1));
        assertEquals(32, WorkerState.run(12, 1));
        assertEquals(127, WorkerState.run(13, 0));
        assertEquals(21, WorkerState.run(13, 2));
        assertEquals(42, WorkerState.run(14, 0));
        assertEquals(2, WorkerState.run(15, 0));
        assertEquals(1, WorkerState.run(15, 1));
        assertThrows(NoClassDefFoundError.class, () -> WorkerState.run(16, 0));
        for (int i = 0; i < 100; i++) assertEquals(77, WorkerState.run(2, 0));
        assertEquals(101, WorkerState.run(11, 0));
        assertEquals(42, WorkerState.run(17, 21));
    }
}
