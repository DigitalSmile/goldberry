package dev.goldberry.bind.internal;

import java.util.List;
import java.util.Objects;

import dev.goldberry.bind.Subscription;

/// One callback registration. Identity belongs to this entry, even when the
/// same listener appears twice or two callbacks compare equal.
///
/// Read more: [Values](https://goldberry.dev/docs/applications.html#values).
public final class Registration<T> {
    private final T listener;

    /// Creates an entry for an event source that replaces its list as a whole.
    public Registration(T listener) {
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    /// Adds one entry to a mutable list. Closing removes only that entry.
    /// The caller's list determines thread safety and iteration order.
    public static <T> Subscription add(List<Registration<T>> listeners, T listener) {
        var entry = new Registration<>(listener);
        listeners.add(entry);
        return () -> listeners.remove(entry);
    }

    /// The callback to invoke when delivering a snapshot containing this entry.
    public T listener() {
        return listener;
    }
}
