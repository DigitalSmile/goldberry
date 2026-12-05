package dev.goldberry.natives.sdl.desktop;

/// The `SDL_SystemCursor` shapes Goldberry asks the platform for.
///
/// Ordinals in a C enum, and upstream is free to insert into the middle of it:
/// `SDL_SYSTEM_CURSOR_POINTER` is 11 in SDL3 and did not exist in SDL2, while
/// `SDL_SYSTEM_CURSOR_HAND` — SDL2's name for the same shape — was 11 for
/// different reasons. Every value here is checked against the compiled SDL by the
/// layout probe, because a wrong one shows the user the wrong cursor
/// and reports no error at all.
///
/// Not the whole enum. SDL3 also has eight per-edge window-resize shapes
/// (`SDL_SYSTEM_CURSOR_NW_RESIZE` and friends) which it documents as possibly
/// falling back to the two-headed arrows below; they are absent because nothing
/// asks for them until client-side decorations do (M3).
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public enum SdlSystemCursor {
    /// Default arrow.
    DEFAULT(0),
    /// Text selection.
    TEXT(1),
    /// Waiting for an operation.
    WAIT(2),
    /// Crosshair for precise pointing.
    CROSSHAIR(3),
    /// Work in progress while pointing remains available.
    PROGRESS(4),
    /// Diagonal resizing from northwest to southeast.
    NWSE_RESIZE(5),
    /// Diagonal resizing from northeast to southwest.
    NESW_RESIZE(6),
    /// Horizontal resizing.
    EW_RESIZE(7),
    /// Vertical resizing.
    NS_RESIZE(8),
    /// Moving in any direction.
    MOVE(9),
    /// An unavailable action or destination.
    NOT_ALLOWED(10),
    /// Pointing hand for a selectable item.
    POINTER(11);

    private final int value;

    SdlSystemCursor(int value) {
        this.value = value;
    }

    /// SDL's `SDL_SystemCursor` value for this shape.
    public int value() {
        return value;
    }

    /// The name the C shim reports this constant under, for the layout probe.
    public String nativeName() {
        return "SDL_SYSTEM_CURSOR_" + name();
    }
}
