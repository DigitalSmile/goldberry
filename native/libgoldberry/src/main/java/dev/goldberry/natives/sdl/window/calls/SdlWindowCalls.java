package dev.goldberry.natives.sdl.window.calls;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

import dev.goldberry.natives.Downcalls;

/// SDL's window calls — creating one, moving it, and taking it down.
///
/// One holder per function: its handle, its address, and a `call` whose
/// parameters are the C prototype’s. See [Downcalls] for why the handle is a
/// `static final` constant and why these live in a package of their own.
public record SdlWindowCalls(
        CreateWindow createWindow,
        CreatePopupWindow createPopupWindow,
        DestroyWindow destroyWindow,
        ShowWindow showWindow,
        SetWindowTitle setWindowTitle,
        SetWindowIcon setWindowIcon,
        MaximizeWindow maximizeWindow,
        RestoreWindow restoreWindow,
        SetWindowFullscreen setWindowFullscreen,
        SetWindowPosition setWindowPosition,
        GetWindowPosition getWindowPosition,
        SetWindowSize setWindowSize,
        SetWindowMinimumSize setWindowMinimumSize,
        GetWindowSize getWindowSize,
        GetWindowSizeInPixels getWindowSizeInPixels,
        GetWindowId getWindowId,
        StartTextInput startTextInput,
        StopTextInput stopTextInput,
        TextInputActive textInputActive,
        SetTextInputArea setTextInputArea,
        GetWindowProperties getWindowProperties,
        GetNumberProperty getNumberProperty,
        GetPointerProperty getPointerProperty,
        FlashWindow flashWindow,
        SetWindowParent setWindowParent,
        SetWindowModal setWindowModal,
        RaiseWindow raiseWindow) {

    /// Binds every function above.
    ///
    /// @param lookup the loaded `libgoldberry`
    public static SdlWindowCalls bind(SymbolLookup lookup) {
        return new SdlWindowCalls(
                new CreateWindow(lookup),
                new CreatePopupWindow(lookup),
                new DestroyWindow(lookup),
                new ShowWindow(lookup),
                new SetWindowTitle(lookup),
                new SetWindowIcon(lookup),
                new MaximizeWindow(lookup),
                new RestoreWindow(lookup),
                new SetWindowFullscreen(lookup),
                new SetWindowPosition(lookup),
                new GetWindowPosition(lookup),
                new SetWindowSize(lookup),
                new SetWindowMinimumSize(lookup),
                new GetWindowSize(lookup),
                new GetWindowSizeInPixels(lookup),
                new GetWindowId(lookup),
                new StartTextInput(lookup),
                new StopTextInput(lookup),
                new TextInputActive(lookup),
                new SetTextInputArea(lookup),
                new GetWindowProperties(lookup),
                new GetNumberProperty(lookup),
                new GetPointerProperty(lookup),
                new FlashWindow(lookup),
                new SetWindowParent(lookup),
                new SetWindowModal(lookup),
                new RaiseWindow(lookup));
    }

    /// Asks the desktop to draw the user's eye to a window: the urgency hint on
    /// X11, a flashing taskbar button on Windows, a bouncing dock icon on macOS.
    ///
    /// `_Bool SDL_FlashWindow(void*, SDL_FlashOperation)`
    public static final class FlashWindow {

        private static final MethodHandle FD_SDL_FlashWindow =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT));

        private final MemorySegment address;

        FlashWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_FlashWindow");
        }

        /// Calls `SDL_FlashWindow`.
        ///
        /// @param window    the window
        /// @param operation `SDL_FLASH_CANCEL`, `…_BRIEFLY` or `…_UNTIL_FOCUSED`
        /// @return false if SDL refused
        public boolean call(MemorySegment window, int operation) {
            try {
                return (boolean) FD_SDL_FlashWindow.invokeExact(address, window, operation);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_FlashWindow", t);
            }
        }
    }

    /// Makes one top-level window belong to another, or to nobody again.
    ///
    /// `_Bool SDL_SetWindowParent(void*, void*)`
    public static final class SetWindowParent {

        private static final MethodHandle FD_SDL_SetWindowParent =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));

        private final MemorySegment address;

        SetWindowParent(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowParent");
        }

        /// Calls `SDL_SetWindowParent`.
        ///
        /// @param window the child
        /// @param parent the parent, or NULL for none
        /// @return false if SDL refused
        public boolean call(MemorySegment window, MemorySegment parent) {
            try {
                return (boolean) FD_SDL_SetWindowParent.invokeExact(address, window, parent);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowParent", t);
            }
        }
    }

    /// Makes a window with a parent modal for it, or not.
    ///
    /// `_Bool SDL_SetWindowModal(void*, _Bool)`
    public static final class SetWindowModal {

        private static final MethodHandle FD_SDL_SetWindowModal =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_BOOLEAN));

        private final MemorySegment address;

        SetWindowModal(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowModal");
        }

        /// Calls `SDL_SetWindowModal`.
        ///
        /// @param window a window that has a parent
        /// @param modal  whether it is modal for that parent
        /// @return false if SDL refused
        public boolean call(MemorySegment window, boolean modal) {
            try {
                return (boolean) FD_SDL_SetWindowModal.invokeExact(address, window, modal);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowModal", t);
            }
        }
    }

    /// Brings a window to the front and asks for the keyboard.
    ///
    /// `_Bool SDL_RaiseWindow(void*)`
    public static final class RaiseWindow {

        private static final MethodHandle FD_SDL_RaiseWindow =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        RaiseWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_RaiseWindow");
        }

        /// Calls `SDL_RaiseWindow`.
        ///
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_RaiseWindow.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_RaiseWindow", t);
            }
        }
    }

    /// Tells the platform where the text being typed is, so a candidate window
    /// can be put beside it rather than wherever the compositor guesses.
    ///
    /// `bool SDL_SetTextInputArea(SDL_Window* window, const SDL_Rect* rect, int cursor)`
    ///
    /// The rectangle is in the window's own **logical** coordinates, and `cursor`
    /// is the caret's offset from its left edge — an input method uses the first
    /// to keep its list clear of the text and the second to align it under the
    /// insertion point.
    public static final class SetTextInputArea {

        private static final MethodHandle FD_SDL_SetTextInputArea =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, JAVA_INT));

        private final MemorySegment address;

        SetTextInputArea(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetTextInputArea");
        }

        /// Calls `SDL_SetTextInputArea`.
        ///
        /// @param window the window being typed into
        /// @param rect   an `SDL_Rect`, or NULL to clear the area
        /// @param cursor the caret's x offset within `rect`
        public boolean call(MemorySegment window, MemorySegment rect, int cursor) {
            try {
                return (boolean) FD_SDL_SetTextInputArea.invokeExact(address, window, rect, cursor);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetTextInputArea", t);
            }
        }
    }

    /// Creates a top-level window.
    ///
    /// `void* SDL_CreateWindow(void*, int, int, int64_t)`
    public static final class CreateWindow {

        private static final MethodHandle FD_SDL_CreateWindow =
                Downcalls.link(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_LONG));

        private final MemorySegment address;

        CreateWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_CreateWindow");
        }

        /// Calls `SDL_CreateWindow`.
        ///
        /// @param title the title, NUL-terminated
        /// @param width in logical pixels
        /// @param height in logical pixels
        /// @param flags a mask of `SDL_WINDOW_*` flags
        /// @return an `SDL_Window*`, or NULL on failure
        public MemorySegment call(MemorySegment title, int width, int height, long flags) {
            try {
                return (MemorySegment) FD_SDL_CreateWindow.invokeExact(address, title, width, height, flags);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_CreateWindow", t);
            }
        }
    }

    /// Creates a window owned by another, positioned in its coordinates.
    ///
    /// A driver with no popup support refuses this, which is the answer a menu
    /// has to be able to hear.
    ///
    /// `void* SDL_CreatePopupWindow(void*, int, int, int, int, int64_t)`
    public static final class CreatePopupWindow {

        private static final MethodHandle FD_SDL_CreatePopupWindow = Downcalls.link(
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));

        private final MemorySegment address;

        CreatePopupWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_CreatePopupWindow");
        }

        /// Calls `SDL_CreatePopupWindow`.
        ///
        /// @param parent the owning `SDL_Window*`
        /// @param offsetX relative to the parent’s client area
        /// @param offsetY relative to the parent’s client area
        /// @param width in logical pixels
        /// @param height in logical pixels
        /// @param flags a mask of `SDL_WINDOW_*` flags; one of TOOLTIP or POPUP_MENU is required
        /// @return an `SDL_Window*`, or NULL on failure
        public MemorySegment call(MemorySegment parent, int offsetX, int offsetY, int width, int height, long flags) {
            try {
                return (MemorySegment)
                        FD_SDL_CreatePopupWindow.invokeExact(address, parent, offsetX, offsetY, width, height, flags);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_CreatePopupWindow", t);
            }
        }
    }

    /// Destroys a window and everything hanging off it.
    ///
    /// `void SDL_DestroyWindow(void*)`
    public static final class DestroyWindow {

        private static final MethodHandle FD_SDL_DestroyWindow = Downcalls.link(FunctionDescriptor.ofVoid(ADDRESS));

        private final MemorySegment address;

        DestroyWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_DestroyWindow");
        }

        /// Calls `SDL_DestroyWindow`.
        ///
        /// @param window the window to destroy
        public void call(MemorySegment window) {
            try {
                FD_SDL_DestroyWindow.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_DestroyWindow", t);
            }
        }
    }

    /// Maps the window. Nothing is on screen before this.
    ///
    /// `_Bool SDL_ShowWindow(void*)`
    public static final class ShowWindow {

        private static final MethodHandle FD_SDL_ShowWindow =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        ShowWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_ShowWindow");
        }

        /// Calls `SDL_ShowWindow`.
        ///
        /// @param window the window to map
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_ShowWindow.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_ShowWindow", t);
            }
        }
    }

    /// Sets the window’s title.
    ///
    /// `_Bool SDL_SetWindowTitle(void*, void*)`
    public static final class SetWindowTitle {

        private static final MethodHandle FD_SDL_SetWindowTitle =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));

        private final MemorySegment address;

        SetWindowTitle(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowTitle");
        }

        /// Calls `SDL_SetWindowTitle`.
        ///
        /// @param title the title, NUL-terminated
        /// @return false if SDL refused
        public boolean call(MemorySegment window, MemorySegment title) {
            try {
                return (boolean) FD_SDL_SetWindowTitle.invokeExact(address, window, title);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowTitle", t);
            }
        }
    }

    /// Sets the picture the taskbar, the dock and the window switcher show for a
    /// window.
    ///
    /// SDL converts the surface, and every alternate hung off it, into its own
    /// copy before this returns, so the caller's surface and pixels need only
    /// outlive the call.
    ///
    /// `_Bool SDL_SetWindowIcon(void*, void*)`
    public static final class SetWindowIcon {

        private static final MethodHandle FD_SDL_SetWindowIcon =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS));

        private final MemorySegment address;

        SetWindowIcon(SymbolLookup lookup) {
            // Optional: a `libgoldberry` built before the export must keep opening
            // windows, and a window with the platform's generic icon is still a
            // window.
            this.address = Downcalls.optionalSymbol(lookup, "SDL_SetWindowIcon");
        }

        /// Whether this build of the library exports it.
        public boolean isAvailable() {
            return address != null;
        }

        /// Calls `SDL_SetWindowIcon`.
        ///
        /// @param icon an `SDL_Surface*`, possibly with alternates
        /// @return false if SDL refused — on Wayland, a compositor without the
        ///         `xdg-toplevel-icon` protocol is one
        public boolean call(MemorySegment window, MemorySegment icon) {
            try {
                return (boolean) FD_SDL_SetWindowIcon.invokeExact(address, window, icon);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowIcon", t);
            }
        }
    }

    /// Asks the window manager to maximize the window.
    ///
    /// `_Bool SDL_MaximizeWindow(void*)`
    ///
    /// **A request rather than a setter.** On every platform this is a message to
    /// the window manager, which may refuse it — a tiling compositor has its own
    /// idea — so what it returns is whether SDL accepted the *ask*, and the state
    /// is `SDL_EVENT_WINDOW_MAXIMIZED` arriving afterwards.
    public static final class MaximizeWindow {

        private static final MethodHandle FD_SDL_MaximizeWindow =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        MaximizeWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_MaximizeWindow");
        }

        /// Calls `SDL_MaximizeWindow`.
        ///
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_MaximizeWindow.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_MaximizeWindow", t);
            }
        }
    }

    /// Asks for the window's ordinary size back — [MaximizeWindow]'s undo, and
    /// also un-minimizes.
    ///
    /// `_Bool SDL_RestoreWindow(void*)`
    public static final class RestoreWindow {

        private static final MethodHandle FD_SDL_RestoreWindow =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        RestoreWindow(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_RestoreWindow");
        }

        /// Calls `SDL_RestoreWindow`.
        ///
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_RestoreWindow.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_RestoreWindow", t);
            }
        }
    }

    /// Asks for the window to go fullscreen, or to come back to a window.
    ///
    /// `_Bool SDL_SetWindowFullscreen(void*, _Bool)`
    ///
    /// **A request rather than a setter**, as [MaximizeWindow] is. SDL uses
    /// borderless fullscreen on the desktop's own mode unless an exclusive mode
    /// was set, which nothing here does: a video over the whole screen wants
    /// the display left as it is. On macOS the change is an animated move to a
    /// Space and is asynchronous, so the state is
    /// `SDL_EVENT_WINDOW_ENTER_FULLSCREEN` or `…_LEAVE_FULLSCREEN` arriving
    /// afterwards.
    public static final class SetWindowFullscreen {

        private static final MethodHandle FD_SDL_SetWindowFullscreen =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_BOOLEAN));

        private final MemorySegment address;

        SetWindowFullscreen(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowFullscreen");
        }

        /// Calls `SDL_SetWindowFullscreen`.
        ///
        /// @return false if SDL refused
        public boolean call(MemorySegment window, boolean fullscreen) {
            try {
                return (boolean) FD_SDL_SetWindowFullscreen.invokeExact(address, window, fullscreen);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowFullscreen", t);
            }
        }
    }

    /// Moves the window.
    ///
    /// `_Bool SDL_SetWindowPosition(void*, int, int)`
    public static final class SetWindowPosition {

        private static final MethodHandle FD_SDL_SetWindowPosition =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));

        private final MemorySegment address;

        SetWindowPosition(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowPosition");
        }

        /// Calls `SDL_SetWindowPosition`.
        ///
        /// @param x in the parent’s coordinates for a popup, the display’s for a top-level window
        /// @param y the same
        /// @return false if SDL refused
        public boolean call(MemorySegment window, int x, int y) {
            try {
                return (boolean) FD_SDL_SetWindowPosition.invokeExact(address, window, x, y);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowPosition", t);
            }
        }
    }

    /// Reads where the window is.
    ///
    /// `_Bool SDL_GetWindowPosition(void*, void*, void*)`
    public static final class GetWindowPosition {

        private static final MethodHandle FD_SDL_GetWindowPosition =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS));

        private final MemorySegment address;

        GetWindowPosition(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetWindowPosition");
        }

        /// Calls `SDL_GetWindowPosition`.
        ///
        /// @param outX a caller-allocated `int*`
        /// @param outY a caller-allocated `int*`
        /// @return false if SDL refused
        public boolean call(MemorySegment window, MemorySegment outX, MemorySegment outY) {
            try {
                return (boolean) FD_SDL_GetWindowPosition.invokeExact(address, window, outX, outY);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetWindowPosition", t);
            }
        }
    }

    /// Resizes the window.
    ///
    /// `_Bool SDL_SetWindowSize(void*, int, int)`
    public static final class SetWindowSize {

        private static final MethodHandle FD_SDL_SetWindowSize =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));

        private final MemorySegment address;

        SetWindowSize(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowSize");
        }

        /// Calls `SDL_SetWindowSize`.
        ///
        /// @param width in logical pixels
        /// @param height in logical pixels
        /// @return false if SDL refused
        public boolean call(MemorySegment window, int width, int height) {
            try {
                return (boolean) FD_SDL_SetWindowSize.invokeExact(address, window, width, height);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowSize", t);
            }
        }
    }

    /// Sets the smallest the **user** may drag the window to.
    ///
    /// Enforced by the window manager rather than by the application, which is
    /// the point: the pointer stops at the edge instead of the window shrinking
    /// and springing back. Zero on either axis removes the constraint, which is
    /// SDL’s own reading of it.
    ///
    /// `_Bool SDL_SetWindowMinimumSize(void*, int, int)`
    public static final class SetWindowMinimumSize {

        private static final MethodHandle FD_SDL_SetWindowMinimumSize =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT));

        private final MemorySegment address;

        SetWindowMinimumSize(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_SetWindowMinimumSize");
        }

        /// Calls `SDL_SetWindowMinimumSize`.
        ///
        /// @param width in logical pixels, or 0 for no minimum
        /// @param height in logical pixels, or 0 for no minimum
        /// @return false if SDL refused
        public boolean call(MemorySegment window, int width, int height) {
            try {
                return (boolean) FD_SDL_SetWindowMinimumSize.invokeExact(address, window, width, height);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_SetWindowMinimumSize", t);
            }
        }
    }

    /// Reads the window’s size in **logical** pixels.
    ///
    /// `_Bool SDL_GetWindowSize(void*, void*, void*)`
    public static final class GetWindowSize {

        private static final MethodHandle FD_SDL_GetWindowSize =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS));

        private final MemorySegment address;

        GetWindowSize(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetWindowSize");
        }

        /// Calls `SDL_GetWindowSize`.
        ///
        /// @param outWidth a caller-allocated `int*`
        /// @param outHeight a caller-allocated `int*`
        /// @return false if SDL refused
        public boolean call(MemorySegment window, MemorySegment outWidth, MemorySegment outHeight) {
            try {
                return (boolean) FD_SDL_GetWindowSize.invokeExact(address, window, outWidth, outHeight);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetWindowSize", t);
            }
        }
    }

    /// Reads the window’s size in **physical** pixels.
    ///
    /// The pair with [SdlWindowCalls.GetWindowSize] is what a fractional display
    /// scale is: the two disagree by exactly that factor.
    ///
    /// `_Bool SDL_GetWindowSizeInPixels(void*, void*, void*)`
    public static final class GetWindowSizeInPixels {

        private static final MethodHandle FD_SDL_GetWindowSizeInPixels =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS));

        private final MemorySegment address;

        GetWindowSizeInPixels(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetWindowSizeInPixels");
        }

        /// Calls `SDL_GetWindowSizeInPixels`.
        ///
        /// @param outWidth a caller-allocated `int*`
        /// @param outHeight a caller-allocated `int*`
        /// @return false if SDL refused
        public boolean call(MemorySegment window, MemorySegment outWidth, MemorySegment outHeight) {
            try {
                return (boolean) FD_SDL_GetWindowSizeInPixels.invokeExact(address, window, outWidth, outHeight);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetWindowSizeInPixels", t);
            }
        }
    }

    /// The window’s id, which is what an event carries instead of a pointer.
    ///
    /// `int SDL_GetWindowID(void*)`
    public static final class GetWindowId {

        private static final MethodHandle FD_SDL_GetWindowID = Downcalls.link(FunctionDescriptor.of(JAVA_INT, ADDRESS));

        private final MemorySegment address;

        GetWindowId(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetWindowID");
        }

        /// Calls `SDL_GetWindowID`.
        ///
        /// @return an `SDL_WindowID`, or 0 on failure
        public int call(MemorySegment window) {
            try {
                return (int) FD_SDL_GetWindowID.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetWindowID", t);
            }
        }
    }

    /// Asks the platform to start delivering composed text.
    ///
    /// Nothing produces `SDL_EVENT_TEXT_INPUT` until this is called, which is why
    /// a field that never asked never sees a keystroke.
    ///
    /// `_Bool SDL_StartTextInput(void*)`
    public static final class StartTextInput {

        private static final MethodHandle FD_SDL_StartTextInput =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        StartTextInput(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_StartTextInput");
        }

        /// Calls `SDL_StartTextInput`.
        ///
        /// @param window the window that should receive text
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_StartTextInput.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_StartTextInput", t);
            }
        }
    }

    /// Stops text delivery for the window.
    ///
    /// `_Bool SDL_StopTextInput(void*)`
    public static final class StopTextInput {

        private static final MethodHandle FD_SDL_StopTextInput =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        StopTextInput(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_StopTextInput");
        }

        /// Calls `SDL_StopTextInput`.
        ///
        /// @return false if SDL refused
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_StopTextInput.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_StopTextInput", t);
            }
        }
    }

    /// Whether text delivery is on for the window.
    ///
    /// `_Bool SDL_TextInputActive(void*)`
    public static final class TextInputActive {

        private static final MethodHandle FD_SDL_TextInputActive =
                Downcalls.link(FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS));

        private final MemorySegment address;

        TextInputActive(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_TextInputActive");
        }

        /// Calls `SDL_TextInputActive`.
        ///
        /// @return true if active
        public boolean call(MemorySegment window) {
            try {
                return (boolean) FD_SDL_TextInputActive.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_TextInputActive", t);
            }
        }
    }

    /// The property bag a window carries, which is where the platform's own
    /// handle for it lives.
    ///
    /// `SDL_PropertiesID SDL_GetWindowProperties(SDL_Window*)` — an unsigned
    /// 32-bit id, not a pointer.
    public static final class GetWindowProperties {

        private static final MethodHandle FD_SDL_GetWindowProperties =
                Downcalls.link(FunctionDescriptor.of(JAVA_INT, ADDRESS));

        private final MemorySegment address;

        GetWindowProperties(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetWindowProperties");
        }

        public int call(MemorySegment window) {
            try {
                return (int) FD_SDL_GetWindowProperties.invokeExact(address, window);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetWindowProperties", t);
            }
        }
    }

    /// A numeric property, which is how X11 reports a `Window` — an integer id
    /// rather than a pointer.
    ///
    /// `Sint64 SDL_GetNumberProperty(SDL_PropertiesID, const char*, Sint64)`
    public static final class GetNumberProperty {

        private static final MethodHandle FD_SDL_GetNumberProperty =
                Downcalls.link(FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));

        private final MemorySegment address;

        GetNumberProperty(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetNumberProperty");
        }

        public long call(int properties, MemorySegment name, long fallback) {
            try {
                return (long) FD_SDL_GetNumberProperty.invokeExact(address, properties, name, fallback);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetNumberProperty", t);
            }
        }
    }

    /// A pointer property, which is how Windows reports an `HWND` and macOS an
    /// `NSWindow`.
    ///
    /// `void *SDL_GetPointerProperty(SDL_PropertiesID, const char*, void*)`
    public static final class GetPointerProperty {

        private static final MethodHandle FD_SDL_GetPointerProperty =
                Downcalls.link(FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS));

        private final MemorySegment address;

        GetPointerProperty(SymbolLookup lookup) {
            this.address = Downcalls.symbol(lookup, "SDL_GetPointerProperty");
        }

        public MemorySegment call(int properties, MemorySegment name, MemorySegment fallback) {
            try {
                return (MemorySegment) FD_SDL_GetPointerProperty.invokeExact(address, properties, name, fallback);
            } catch (Throwable t) {
                throw Downcalls.failure("SDL_GetPointerProperty", t);
            }
        }
    }
}
