package dev.goldberry.widgets.overlay.tour;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Host;
import dev.goldberry.Overlay;

/// Starting a tour — the half of a tour that needs a [Host].
///
/// A tour is declared as a list of [Stop]s and *started* by a call, exactly as a
/// `menu` is declared and opened by one:
/// both need to resolve a target id against the painted frame and to put
/// something on the window, and neither is a thing a widget tree can do to
/// itself.
///
/// ```java
/// Tours.start(host, List.of(
///         new Stop("save-button", "Saving", "Everything is written here."),
///         new Stop("theme-picker", "Themes", "And the whole window follows.")));
/// ```
///
/// Read more: [Overlays](https://goldberry.dev/docs/components/overlays.html#tours).
public final class Tours {

    private Tours() {}

    /// Starts `stops` over `host`'s window, returning the overlay so a caller can
    /// end it early.
    ///
    /// A tour with no stops is not started, and that is deliberately not an
    /// error: a tour assembled from a filtered list is empty exactly when nothing
    /// in it applies, and throwing would make "nothing to show you" a crash.
    public static @Nullable Overlay start(Host host, List<Stop> stops) {
        return start(host, stops, () -> {});
    }

    /// The same, with something to run when the tour ends — however it ends.
    ///
    /// Called for a tour that was finished, one that was skipped and one that ran
    /// out of stops it could find. An application that wants to know *how* it
    /// ended wants a different API than a tour; what this is for is putting the
    /// "don't show me again" flag away.
    public static @Nullable Overlay start(Host host, List<Stop> stops, Runnable onEnd) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(stops, "stops");
        Objects.requireNonNull(onEnd, "onEnd");
        if (stops.isEmpty()) {
            onEnd.run();
            return null;
        }
        // A host can build the tour before returning its overlay.
        class Completion {
            private @Nullable Overlay handle;
            private boolean ended;

            void finish() {
                if (ended) {
                    return;
                }
                ended = true;
                if (handle != null) {
                    handle.remove();
                }
                onEnd.run();
            }
        }
        var completion = new Completion();
        var overlay = host.fill(new Tour(stops, host, completion::finish));
        completion.handle = overlay;
        if (completion.ended) {
            overlay.remove();
        }
        return overlay;
    }
}
