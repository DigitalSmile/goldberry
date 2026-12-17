package dev.goldberry.natives.x11;

import org.jspecify.annotations.Nullable;

/// Frame properties on the X11 client window owned by SDL. Use on the UI
/// thread while both the borrowed display and the client window are live.
public interface MutterHints {

    /// Returns null when Xlib or the required window manager atoms are unavailable.
    static @Nullable MutterHints open(long display, long window) {
        return XlibMutterHints.open(display, window);
    }

    /// Whether Mutter has requested a frame for this client.
    boolean framed();

    /// The top extent reported by the window manager, or zero if unknown.
    int top();

    /// Whether the decoration hints exactly match SDL's decorated window.
    boolean decorated();

    /// Whether the hints still match the request to remove the frame.
    boolean undecorated();

    /// Replaces only the client's Motif decoration hints with SDL's requested form.
    void decorations(boolean enabled);
}
