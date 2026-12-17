package dev.goldberry.natives.x11;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import java.util.NoSuchElementException;

import org.jspecify.annotations.Nullable;

import dev.goldberry.natives.Downcalls;

/// Xlib stores format-32 property items as native longs on LP64.
final class XlibMutterHints implements MutterHints {
    private static final long CARDINAL = 6;
    private static final long[] DECORATED = {2, 0, 1, 0, 0};
    private static final long[] UNDECORATED = {2, 0, 0, 0, 0};

    private static final FunctionDescriptor INTERN =
            Downcalls.describe(FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS, JAVA_INT));
    private static final FunctionDescriptor GET = Downcalls.describe(FunctionDescriptor.of(
            JAVA_INT, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, ADDRESS, ADDRESS,
            ADDRESS, ADDRESS, ADDRESS));
    private static final FunctionDescriptor CHANGE = Downcalls.describe(FunctionDescriptor.of(
            JAVA_INT, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
    private static final FunctionDescriptor INT_POINTER = Downcalls.describe(FunctionDescriptor.of(JAVA_INT, ADDRESS));

    private record Calls(
            MethodHandle intern, MethodHandle get, MethodHandle change, MethodHandle free, MethodHandle flush) {
        static final @Nullable Calls INSTANCE = load();

        @SuppressWarnings("restricted")
        private static @Nullable Calls load() {
            try {
                var lib = SymbolLookup.libraryLookup(XlibVisuals.SONAME, Arena.global());
                return new Calls(
                        Downcalls.link(INTERN).bindTo(lib.findOrThrow("XInternAtom")),
                        Downcalls.link(GET).bindTo(lib.findOrThrow("XGetWindowProperty")),
                        Downcalls.link(CHANGE).bindTo(lib.findOrThrow("XChangeProperty")),
                        Downcalls.link(INT_POINTER).bindTo(lib.findOrThrow("XFree")),
                        Downcalls.link(INT_POINTER).bindTo(lib.findOrThrow("XFlush")));
            } catch (IllegalArgumentException | NoSuchElementException unavailable) {
                return null;
            }
        }
    }

    private final Calls calls;
    private final MemorySegment display;
    private final long window;
    private final long frame;
    private final long extents;
    private final long motif;

    static @Nullable MutterHints open(long display, long window) {
        if (display == 0 || window == 0 || Calls.INSTANCE == null) {
            return null;
        }
        var hints = new XlibMutterHints(Calls.INSTANCE, MemorySegment.ofAddress(display), window);
        return hints.frame == 0 || hints.extents == 0 || hints.motif == 0 ? null : hints;
    }

    private XlibMutterHints(Calls calls, MemorySegment display, long window) {
        this.calls = calls;
        this.display = display;
        this.window = window;
        try (var arena = Arena.ofConfined()) {
            frame = (long) calls.intern().invokeExact(display, arena.allocateFrom("_MUTTER_NEEDS_FRAME"), 1);
            extents = (long) calls.intern().invokeExact(display, arena.allocateFrom("_NET_FRAME_EXTENTS"), 1);
            motif = (long) calls.intern().invokeExact(display, arena.allocateFrom("_MOTIF_WM_HINTS"), 1);
        } catch (Throwable t) {
            throw Downcalls.failure("XInternAtom", t);
        }
    }

    @SuppressWarnings("restricted")
    private long @Nullable [] property(long atom, long type, int count) {
        try (var arena = Arena.ofConfined()) {
            var actual = arena.allocate(JAVA_LONG);
            var format = arena.allocate(JAVA_INT);
            var items = arena.allocate(JAVA_LONG);
            var after = arena.allocate(JAVA_LONG);
            var data = arena.allocate(ADDRESS);
            int status = (int) calls.get()
                    .invokeExact(display, window, atom, 0L, (long) count, 0, type, actual, format, items, after, data);
            var result = data.get(ADDRESS, 0);
            if (result.equals(MemorySegment.NULL)) {
                return null;
            }
            try {
                if (status != 0
                        || actual.get(JAVA_LONG, 0) != type
                        || format.get(JAVA_INT, 0) != 32
                        || items.get(JAVA_LONG, 0) != count
                        || after.get(JAVA_LONG, 0) != 0) {
                    return null;
                }
                return result.reinterpret((long) count * Long.BYTES).toArray(JAVA_LONG);
            } finally {
                int _ = (int) calls.free().invokeExact(result);
            }
        } catch (Throwable t) {
            throw Downcalls.failure("XGetWindowProperty", t);
        }
    }

    @Override
    public boolean framed() {
        var value = property(frame, CARDINAL, 1);
        return value != null && value[0] == 1;
    }

    @Override
    public int top() {
        var value = property(extents, CARDINAL, 4);
        return value != null && value[2] > 0 && value[2] <= Integer.MAX_VALUE ? (int) value[2] : 0;
    }

    @Override
    public boolean decorated() {
        return Arrays.equals(DECORATED, property(motif, motif, DECORATED.length));
    }

    @Override
    public boolean undecorated() {
        return Arrays.equals(UNDECORATED, property(motif, motif, UNDECORATED.length));
    }

    @Override
    public void decorations(boolean enabled) {
        try (var arena = Arena.ofConfined()) {
            var hints = enabled ? DECORATED : UNDECORATED;
            var data = arena.allocateFrom(JAVA_LONG, hints);
            int _ = (int) calls.change().invokeExact(display, window, motif, motif, 32, 0, data, hints.length);
            int _ = (int) calls.flush().invokeExact(display);
        } catch (Throwable t) {
            throw Downcalls.failure("XChangeProperty", t);
        }
    }
}
