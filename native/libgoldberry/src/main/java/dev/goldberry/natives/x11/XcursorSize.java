package dev.goldberry.natives.x11;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.NoSuchElementException;

import org.jspecify.annotations.Nullable;

import dev.goldberry.natives.Downcalls;

/// Refreshes the cursor theme size on SDL's X11 connection after a desktop scale change.
/// Called on SDL's UI thread. Only the temporary connection belongs to this class.
public final class XcursorSize {

    private static final FunctionDescriptor OPEN = Downcalls.describe(FunctionDescriptor.of(ADDRESS, ADDRESS));
    private static final FunctionDescriptor READ = Downcalls.describe(FunctionDescriptor.of(JAVA_INT, ADDRESS));
    private static final FunctionDescriptor SET =
            Downcalls.describe(FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));

    private XcursorSize() {}

    record Calls(MethodHandle open, MethodHandle close, MethodHandle getSize, MethodHandle setSize) {
        static final @Nullable Calls INSTANCE = load();

        @SuppressWarnings("restricted")
        private static @Nullable Calls load() {
            try {
                var xlib = SymbolLookup.libraryLookup(XlibVisuals.SONAME, Arena.global());
                var cursor = SymbolLookup.libraryLookup("libXcursor.so.1", Arena.global());
                return new Calls(
                        Downcalls.link(OPEN).bindTo(xlib.findOrThrow("XOpenDisplay")),
                        Downcalls.link(READ).bindTo(xlib.findOrThrow("XCloseDisplay")),
                        Downcalls.link(READ).bindTo(cursor.findOrThrow("XcursorGetDefaultSize")),
                        Downcalls.link(SET).bindTo(cursor.findOrThrow("XcursorSetDefaultSize")));
            } catch (IllegalArgumentException | NoSuchElementException unavailable) {
                return null;
            }
        }
    }

    /// Returns whether new system cursors should be loaded for the SDL display.
    public static boolean refresh(long display) {
        if (display == 0) {
            return false;
        }
        var calls = Calls.INSTANCE;
        if (calls == null) {
            return false;
        }
        var target = MemorySegment.ofAddress(display);
        try {
            // Xlib and Xcursor both cache resources per connection. A fresh read honours explicit cursor sizes.
            var fresh = (MemorySegment) calls.open().invokeExact(MemorySegment.NULL);
            if (fresh.equals(MemorySegment.NULL)) {
                return false;
            }
            try {
                int size = (int) calls.getSize().invokeExact(fresh);
                return size > 0
                        && size != (int) calls.getSize().invokeExact(target)
                        && (int) calls.setSize().invokeExact(target, size) != 0;
            } finally {
                int _ = (int) calls.close().invokeExact(fresh);
            }
        } catch (Throwable t) {
            throw Downcalls.failure("XcursorSetDefaultSize", t);
        }
    }
}
