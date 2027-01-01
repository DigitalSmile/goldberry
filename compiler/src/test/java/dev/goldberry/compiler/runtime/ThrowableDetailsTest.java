package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ThrowableDetailsTest {
    @Test
    void retainsTheOriginalTraceFieldsAndLinksOnRethrow() {
        assertEquals(9, ThrowableDetails.run(0, 9));
        assertEquals(19, ThrowableDetails.run(1, 0));
        var error = assertThrows(ThrowableDetails.Failure.class, () -> ThrowableDetails.run(6, 0));
        assertEquals("invalid record", error.getMessage());
        assertEquals("invalid input", error.getCause().getMessage());
        assertEquals("cleanup failed", error.getSuppressed()[0].getMessage());
        assertEquals("fail", error.getStackTrace()[0].getMethodName());
        assertTrue(error.getStackTrace()[0].getLineNumber() > 0);
        assertEquals("capture", error.getStackTrace()[1].getMethodName());
        assertEquals(5, ThrowableDetails.run(5, 0));
        assertEquals(16, ThrowableDetails.run(7, 9));
        assertEquals(10, ThrowableDetails.run(8, 0));
        assertEquals(99, ThrowableDetails.run(9, 0));
        assertEquals(17, ThrowableDetails.run(11, 0));
    }

    @Test
    void observesInitializationFailureAtTheProtectedReadAndWrite() {
        assertEquals(10, ThrowableDetails.run(3, 9));
        assertEquals(11, ThrowableDetails.run(3, 9));
        assertEquals(12, ThrowableDetails.run(4, 9));
        assertEquals(13, ThrowableDetails.run(4, 9));
    }
}
