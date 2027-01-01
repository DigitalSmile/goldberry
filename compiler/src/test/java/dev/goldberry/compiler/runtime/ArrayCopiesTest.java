package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/// HotSpot reference for the cases in array_copies_test.c.
class ArrayCopiesTest {
    @Test
    void handlesOverlapAndIndependentClones() {
        assertEquals(1123, ArrayCopies.run(0, 0));
        assertEquals(1, ArrayCopies.run(1, 0));
        assertEquals(42, ArrayCopies.run(8, 1536));
        assertEquals(42, ArrayCopies.run(8, 2048));
        assertEquals(1, ArrayCopies.run(10, 0));
    }

    @Test
    void rejectsBadRangesBeforeWritingAndAllowsEmptyCopiesAtTheEnd() {
        for (int op = 2; op <= 4; op++) {
            assertEquals(-78, ArrayCopies.run(op, -1));
            assertEquals(-78, ArrayCopies.run(op, 3));
            assertEquals(-78, ArrayCopies.run(op, Integer.MAX_VALUE));
        }
        assertEquals(12, ArrayCopies.run(4, 2));
        assertEquals(78, ArrayCopies.run(5, 0));
        assertEquals(-78, ArrayCopies.run(5, Integer.MAX_VALUE));
    }

    @Test
    void checksNullAndArrayKindsEvenForEmptyCopies() {
        assertEquals(1, ArrayCopies.run(6, 0));
        assertEquals(1, ArrayCopies.run(6, 1));
        for (int x = 0; x < 3; x++) assertEquals(1, ArrayCopies.run(7, x));
        assertEquals(42, ArrayCopies.run(12, 0));
        assertThrows(ArrayStoreException.class, () -> ArrayCopies.run(12, 1));
        assertEquals(1, ArrayCopies.run(13, 0));
        assertEquals(2, ArrayCopies.run(13, 1));
    }

    @Test
    void commitsOnlyTheAssignablePrefixIncludingNull() {
        assertEquals(1, ArrayCopies.run(9, 2));
        assertEquals(2, ArrayCopies.run(9, 4));
        assertEquals(1, ArrayCopies.run(11, 0));
    }
}
