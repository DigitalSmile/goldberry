package dev.goldberry.input.event;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.widget.Element;

/// A key going down or coming up, as a widget sees it.
///
/// ```java
/// @Override public void onKey(KeyEvent event) {
///     if (event.kind() == KeyEvent.Kind.PRESSED && event.is(Key.ESCAPE)) {
///         close();
///         event.consume();
///     }
/// }
/// ```
///
/// Not text. The two are kept apart because one character can take several
/// keys — a compose sequence, a dead key, an IME conversion — so anything that
/// wants what the user *typed* wants [TextEvent], and anything that wants what
/// they *pressed* wants this. It travels from the window root down to the
/// focused element and back up; [#consume()] stops it, and an unconsumed press
/// then reaches the window's accelerators and Tab traversal.
///
/// Read more: [Input and focus](https://goldberry.dev/docs/guide/input.html#keys-and-text-are-different-events).
public final class KeyEvent {

    /// The physical transition represented by a key event.
    public enum Kind {
        /// The key went down or the platform repeated it.
        PRESSED,
        /// The key came up.
        RELEASED
    }

    private final Kind kind;
    private final Key key;
    private final Modifiers modifiers;
    private final boolean repeat;
    private final @Nullable Element target;
    private Extent bounds = Extent.NONE;
    private Extent part = Extent.NONE;
    private boolean consumed;

    /// Creates an event with the modifiers held at delivery and the focused
    /// target, which may be null. The router supplies handler geometry during dispatch.
    public KeyEvent(Kind kind, Key key, Modifiers modifiers, boolean repeat, @Nullable Element target) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.key = Objects.requireNonNull(key, "key");
        this.modifiers = Objects.requireNonNull(modifiers, "modifiers");
        this.repeat = repeat;
        this.target = target;
    }

    /// Whether this event is a press or a release.
    public Kind kind() {
        return kind;
    }

    /// The key, or [Key#UNKNOWN] for one this toolkit does not name — which is
    /// most of them, because the ones that type a character arrive as text.
    public Key key() {
        return key;
    }

    /// The modifiers held when the event occurred.
    public Modifiers modifiers() {
        return modifiers;
    }

    /// Whether the platform is repeating a held key.
    ///
    /// Worth checking: a handler that moves a cursor wants repeats, and one that
    /// opens a dialog does not.
    public boolean isRepeat() {
        return repeat;
    }

    /// How big the widget about to handle this was when it was last painted.
    ///
    /// A key event carries no position, and for most controls that is the whole
    /// story — `Space` on a button needs no geometry. A scroll view is where it
    /// stops being true: `PageDown` moves by a viewport and stops at an edge, so
    /// it needs exactly the two rectangles the wheel does while pointing at
    /// nothing.
    public Extent bounds() {
        return bounds;
    }

    /// The part named by [Handles#localPart()], or [#bounds()] for a widget that
    /// names none.
    public Extent part() {
        return part;
    }

    /// Re-pointed per handler by the router, exactly as a pointer event's is.
    public void measuredAs(Extent bounds, Extent part) {
        this.bounds = bounds;
        this.part = part;
    }

    /// The focused node this was aimed at, or null if nothing had focus.
    public @Nullable Element target() {
        return target;
    }

    /// Stops propagation and prevents window-level handling of this event.
    public void consume() {
        consumed = true;
    }

    /// Whether a handler has consumed this event.
    public boolean isConsumed() {
        return consumed;
    }

    /// Whether this is `key` with no modifier held — the usual test.
    public boolean is(Key candidate) {
        return key == candidate && modifiers.none();
    }

    @Override
    public String toString() {
        return kind + " " + key + (modifiers.none() ? "" : " (" + modifiers + ")") + (consumed ? " consumed" : "");
    }
}
