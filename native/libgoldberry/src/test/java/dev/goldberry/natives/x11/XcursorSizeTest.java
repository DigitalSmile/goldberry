package dev.goldberry.natives.x11;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.foreign.MemorySegment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class XcursorSizeTest {

    @Test
    @DisplayName("without a display, keep the current cursor")
    void noDisplay() {
        assertFalse(XcursorSize.refresh(0));
    }

    @Test
    @DisplayName("a live X11 connection picks up the desktop cursor size exactly once")
    void staleSize() throws Throwable {
        var calls = XcursorSize.Calls.INSTANCE;
        assumeTrue(calls != null, "libXcursor unavailable");
        var display = (MemorySegment) calls.open().invokeExact(MemorySegment.NULL);
        assumeTrue(display.address() != 0, "no X display");
        try {
            var size = (int) calls.getSize().invokeExact(display);
            assertTrue((int) calls.setSize().invokeExact(display, size + 8) != 0);
            assertTrue(XcursorSize.refresh(display.address()));
            assertEquals(size, (int) calls.getSize().invokeExact(display));
            assertFalse(XcursorSize.refresh(display.address()));
        } finally {
            int _ = (int) calls.close().invokeExact(display);
        }
    }
}
