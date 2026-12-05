package dev.goldberry.natives.sdl.event;

/// The `SDL_EventType` values Goldberry dispatches on.
///
/// Only the ones with a consumer. SDL defines around a hundred; transcribing the
/// rest would be a hundred more chances to mistype a hex literal for no benefit,
/// and an event with no handler is skipped by number anyway.
///
/// Every value here is checked against the compiled SDL by the layout probe:
/// the shim reports what the C preprocessor computed, and a
/// disagreement fails the build. That matters more than it looks. A wrong struct
/// offset usually crashes; a wrong event number does nothing at all — the window
/// simply never closes, and there is no error anywhere to notice.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public enum SdlEventType {

    /// The application was asked to quit — the last window closed, or the session
    /// is ending.
    QUIT(0x100),

    /// The window was shown: mapped, or brought back from being hidden.
    WINDOW_SHOWN(0x202),

    /// The window was hidden: nothing of it is on any screen.
    WINDOW_HIDDEN(0x203),

    /// The window's contents were lost and must be redrawn.
    ///
    /// Also what SDL sends when a window that was [#WINDOW_OCCLUDED] can be
    /// seen again, on the platforms that report occlusion at all.
    WINDOW_EXPOSED(0x204),

    /// The window's top-left corner moved on the desktop.
    ///
    /// Sent liberally, and during a drag continuously — the same way
    /// [#WINDOW_RESIZED] is. What consumes it deduplicates it.
    WINDOW_MOVED(0x205),

    /// The window's logical size changed.
    WINDOW_RESIZED(0x206),

    /// The window's backing store changed size. Distinct from a resize: this also
    /// fires when the scale changes and the logical size does not.
    WINDOW_PIXEL_SIZE_CHANGED(0x207),

    /// The window moved to a display with a different scale.
    WINDOW_DISPLAY_SCALE_CHANGED(0x214),

    /// The window took the keyboard focus.
    WINDOW_FOCUS_GAINED(0x20E),

    /// The window lost the keyboard focus — to another of this application's
    /// windows, or to another application entirely. Which of the two it was is
    /// not in the event: it is whether anything else of ours gained it.
    WINDOW_FOCUS_LOST(0x20F),

    /// The window was minimized to the dock or the task bar.
    WINDOW_MINIMIZED(0x209),

    /// The window is entirely covered: by other windows, or by being on a
    /// Space or a workspace nobody is looking at.
    ///
    /// Reported where the platform says so: macOS's occlusion state, X11's
    /// visibility events under a window manager that sends them. A
    /// [#WINDOW_EXPOSED] says it can be seen again. A desktop that never says
    /// leaves the window counted as visible, which is the safe answer.
    WINDOW_OCCLUDED(0x216),

    /// The window was maximized — by the user or by
    /// [dev.goldberry.natives.sdl.window.calls.SdlWindowCalls.MaximizeWindow].
    ///
    /// **The event is the only truth about the state.** Asking to maximize is a
    /// request a window manager may refuse, delay or grant in part, so a window
    /// is maximized when SDL says it is and not when we asked.
    WINDOW_MAXIMIZED(0x20A),

    /// The window went back to its ordinary size — SDL's `RESTORED`, which is
    /// what un-maximizing and un-minimizing both report.
    WINDOW_RESTORED(0x20B),

    /// The window went fullscreen — by the user (the green button on macOS, a
    /// window manager's key) or by
    /// [dev.goldberry.natives.sdl.window.calls.SdlWindowCalls.SetWindowFullscreen].
    ///
    /// The only truth about the state, as [#WINDOW_MAXIMIZED] is for its own:
    /// on macOS the change is an animated move to a Space of its own and lands
    /// several frames after the ask, and a window manager may refuse it outright.
    WINDOW_ENTER_FULLSCREEN(0x217),

    /// The window left fullscreen — [#WINDOW_ENTER_FULLSCREEN]'s undo, on the
    /// same terms.
    WINDOW_LEAVE_FULLSCREEN(0x218),

    /// The window manager asked for the window to close.
    WINDOW_CLOSE_REQUESTED(0x210),

    /// The pointer moved. `SDL_MouseMotionEvent` carries the position.
    MOUSE_MOTION(0x400),

    /// A mouse button went down. `SDL_MouseButtonEvent`.
    MOUSE_BUTTON_DOWN(0x401),

    /// A mouse button came up.
    MOUSE_BUTTON_UP(0x402),

    /// The wheel turned, or a touchpad scrolled. `SDL_MouseWheelEvent`.
    MOUSE_WHEEL(0x403),

    /// Two fingers began to pinch on a touchpad or a touchscreen.
    /// `SDL_PinchFingerEvent`.
    PINCH_BEGIN(0x710),

    /// The pinch changed its scale, by the factor since the last update.
    PINCH_UPDATE(0x711),

    /// The fingers lifted.
    PINCH_END(0x712),

    /// A key went down. `SDL_KeyboardEvent`.
    KEY_DOWN(0x300),

    /// A key came up.
    KEY_UP(0x301),

    /// Committed text, already translated by the platform. `SDL_TextInputEvent`.
    ///
    /// Separate from [#KEY_DOWN] on purpose: a key is a key and text is
    /// text, and on a compose or IME sequence several keys produce one character.
    TEXT_INPUT(0x303),

    /// The composition string an input method is assembling — `SDL_TextEditingEvent`.
    ///
    /// Not an edit, and that is the whole of why it is a separate event:
    /// a Japanese, Chinese or Korean user sees an underlined string
    /// being built and chooses among candidates, and only what they accept
    /// arrives as [#TEXT_INPUT]. A toolkit that inserted this into the document
    /// would be inserting text the user has not chosen, and then deleting it.
    ///
    /// Arrives only between `SDL_StartTextInput` and `SDL_StopTextInput`, and
    /// an empty string means the composition has ended.
    TEXT_EDITING(0x302),

    /// The desktop's light-or-dark setting changed — SDL's
    /// `SDL_EVENT_SYSTEM_THEME_CHANGED`.
    ///
    /// **Not a window event**, though SDL delivers it through the same queue: it
    /// concerns the session, so it carries no window id and whoever translates it
    /// tells every window there is. It arrives while the application is running,
    /// which on every desktop with a sunset schedule is once a day.
    SYSTEM_THEME_CHANGED(0x108),

    /// The clipboard's contents changed — `SDL_EVENT_CLIPBOARD_UPDATE`.
    ///
    /// Not a window event either. Sent when another application takes the
    /// clipboard and when this one writes it, so it means "ask again", not
    /// "somebody else copied".
    CLIPBOARD_UPDATE(0x900),

    /// One file of a drag-and-drop gesture was dropped on a window —
    /// `SDL_EVENT_DROP_FILE`.
    ///
    /// `SDL_DropEvent.data` is the file's name and dies at the next pump, like
    /// every other string SDL hands over in an event.
    DROP_FILE(0x1000),

    /// One **line** of dropped text arrived — `SDL_EVENT_DROP_TEXT`.
    ///
    /// `SDL_DropEvent.data` is the text, with the same lifetime as
    /// [#DROP_FILE]'s name: it dies at the next pump.
    ///
    /// One line, not one drop. SDL tokenises the payload on `\r\n` and calls
    /// `SDL_SendDropText` per token on every platform that has one — Wayland,
    /// Windows, macOS and Emscripten all loop — so a two-line selection arrives
    /// as two of these and the separators are gone. Which is why this is the same
    /// shape as [#DROP_FILE] and not a single event: the toolkit reassembles both
    /// the same way.
    DROP_TEXT(0x1001),

    /// The pointer moved over the window while a drag was in progress —
    /// `SDL_EVENT_DROP_POSITION`.
    ///
    /// Not surfaced as an event of its own: what it is read for is the
    /// **position**, which the drop that follows it may or may not carry
    /// depending on the platform. The backend keeps the last one so a drop always
    /// knows where it landed.
    DROP_POSITION(0x1004),

    /// The gesture ended — `SDL_EVENT_DROP_COMPLETE`, which arrives once after
    /// however many [#DROP_FILE]s there were, and also after a drag that dropped
    /// nothing.
    DROP_COMPLETE(0x1003),

    /// A new gesture is starting — `SDL_EVENT_DROP_BEGIN`.
    ///
    /// Carries no file and, per SDL's own header, no position. It is read only to
    /// throw away whatever a previous gesture left behind, which on a platform
    /// that sent no `DROP_COMPLETE` would otherwise be dropped twice.
    DROP_BEGIN(0x1002),

    /// An audio device appeared: plugged in, or found when the subsystem
    /// started. Read with [dev.goldberry.natives.sdl.SdlEventBuffer#deviceId()]
    /// and [dev.goldberry.natives.sdl.SdlEventBuffer#deviceIsRecording()].
    ///
    /// Like every device event here, it is queued only while something pumps
    /// events: the window loop does, and nothing else.
    AUDIO_DEVICE_ADDED(0x1100),

    /// An audio device went away. A stream opened on it stops getting samples.
    AUDIO_DEVICE_REMOVED(0x1101),

    /// The system changed a device's format under it.
    AUDIO_DEVICE_FORMAT_CHANGED(0x1102),

    /// A camera appeared.
    CAMERA_DEVICE_ADDED(0x1400),

    /// A camera went away.
    CAMERA_DEVICE_REMOVED(0x1401),

    /// The user allowed an opened camera to be used: frames follow.
    CAMERA_DEVICE_APPROVED(0x1402),

    /// The user refused an opened camera, which will never give a frame.
    CAMERA_DEVICE_DENIED(0x1403),

    /// The base of the user-defined event range. Goldberry's cross-thread wakeup
    /// is pushed as one of these.
    USER(0x8000);

    private final int value;

    SdlEventType(int value) {
        this.value = value;
    }

    /// SDL's `SDL_EventType` value.
    public int value() {
        return value;
    }

    /// The name the C shim reports this constant under, for the layout probe.
    public String nativeName() {
        return "SDL_EVENT_" + name();
    }
}
