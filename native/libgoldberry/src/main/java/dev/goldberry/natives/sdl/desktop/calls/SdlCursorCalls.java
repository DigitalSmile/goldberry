package dev.goldberry.natives.sdl.desktop.calls;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

import dev.goldberry.natives.Downcalls;

/// SDL's cursors — the shapes, the pictures, and showing or hiding them.
///
/// One holder per function: its handle, its address, and a `call` whose
/// parameters are the C prototype’s. See [Downcalls] for why the handle is a
/// `static final` constant and why these live in a package of their own.
public record SdlCursorCalls(
        CreateSystemCursor createSystemCursor,
        CreateColorCursor createColorCursor,
        SetCursor setCursor,
        DestroyCursor destroyCursor,
        ShowCursor showCursor,
        HideCursor hideCursor) {

    /// Binds every function above.
    ///
    /// @param lookup the loaded `libgoldberry`
    public static SdlCursorCalls bind(SymbolLookup lookup) {
        return new SdlCursorCalls(
                new CreateSystemCursor(lookup),
                new CreateColorCursor(lookup),
                new SetCursor(lookup),
                new DestroyCursor(lookup),
                new ShowCursor(lookup),
                new HideCursor(lookup));
    }

    /// Makes one of the platform’s own cursor shapes.
    ///
    /// NULL when the platform has no such shape, which is not an error — it is a
    /// cursor to fall back from.
    ///
    /// `void* SDL_CreateSystemCursor(int)`
    public static final class CreateSystemCursor {

        private static final MethodHandle FD_SDL_CreateSystemCursor =
                Downcalls.link(FunctionDescriptor.of(ADDRESS, JAVA_INT));

        private final MemorySegment address;

        CreateSystemCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_CreateSystemCursor");
        }

        /// Calls `SDL_CreateSystemCursor`.
        ///
        /// @param shape an `SDL_SystemCursor`
        /// @return an `SDL_Cursor*`, or NULL
        public MemorySegment call(int shape) {
            try {
                return (MemorySegment) FD_SDL_CreateSystemCursor.invokeExact(address, shape);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_CreateSystemCursor", t);
            }
        }
    }

    /// Makes a cursor from a picture.
    ///
    /// SDL takes its own copy of the surface, and of the alternates hung off it,
    /// so the surface can be destroyed as soon as this returns.
    ///
    /// `void* SDL_CreateColorCursor(void*, int, int)`
    public static final class CreateColorCursor {

        private static final MethodHandle FD_SDL_CreateColorCursor =
                Downcalls.link(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));

        private final MemorySegment address;

        CreateColorCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_CreateColorCursor");
        }

        /// Calls `SDL_CreateColorCursor`.
        ///
        /// @param surface the picture at 100%, with any larger sizes as its
        ///        alternates
        /// @param hotX    the hot spot's column in `surface`
        /// @param hotY    its row
        /// @return an `SDL_Cursor*`, or NULL
        public MemorySegment call(MemorySegment surface, int hotX, int hotY) {
            try {
                return (MemorySegment) FD_SDL_CreateColorCursor.invokeExact(address, surface, hotX, hotY);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_CreateColorCursor", t);
            }
        }
    }

    /// Sets the active cursor.
    ///
    /// `_Bool SDL_SetCursor(void*)`
    public static final class SetCursor {

        private static final MethodHandle FD_SDL_SetCursor =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        SetCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetCursor");
        }

        /// Calls `SDL_SetCursor`.
        ///
        /// @param cursor the cursor to show
        /// @return false if SDL refused it
        public boolean call(MemorySegment cursor) {
            try {
                return (boolean) FD_SDL_SetCursor.invokeExact(address, cursor);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetCursor", t);
            }
        }
    }

    /// Releases a cursor.
    ///
    /// `void SDL_DestroyCursor(void*)`
    public static final class DestroyCursor {

        private static final MethodHandle FD_SDL_DestroyCursor = Downcalls.link(FunctionDescriptor.ofVoid(ADDRESS));

        private final MemorySegment address;

        DestroyCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_DestroyCursor");
        }

        /// Calls `SDL_DestroyCursor`.
        ///
        /// @param cursor the cursor to release
        public void call(MemorySegment cursor) {
            try {
                FD_SDL_DestroyCursor.invokeExact(address, cursor);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_DestroyCursor", t);
            }
        }
    }

    /// Makes the cursor visible.
    ///
    /// `_Bool SDL_ShowCursor(void)`
    public static final class ShowCursor {

        private static final MethodHandle FD_SDL_ShowCursor = Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN));

        private final MemorySegment address;

        ShowCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_ShowCursor");
        }

        /// Calls `SDL_ShowCursor`.
        ///
        /// @return false only when there is no video subsystem
        public boolean call() {
            try {
                return (boolean) FD_SDL_ShowCursor.invokeExact(address);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_ShowCursor", t);
            }
        }
    }

    /// Hides the cursor.
    ///
    /// `_Bool SDL_HideCursor(void)`
    public static final class HideCursor {

        private static final MethodHandle FD_SDL_HideCursor = Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN));

        private final MemorySegment address;

        HideCursor(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_HideCursor");
        }

        /// Calls `SDL_HideCursor`.
        ///
        /// @return false only when there is no video subsystem
        public boolean call() {
            try {
                return (boolean) FD_SDL_HideCursor.invokeExact(address);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_HideCursor", t);
            }
        }
    }
}
