package dev.goldberry.bind.internal;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

/// Ordered listener delivery for one property or model on the UI thread.
/// Nested changes keep the registrations present when the change occurred.
///
/// Read more: [Values](https://goldberry.dev/docs/applications.html#values).
public final class NotificationQueue {
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>(3);
    private boolean delivering;

    /// Starts with no pending notifications.
    public NotificationQueue() {}

    /// Captures this part of a change before any callback can write again.
    public <T> void enqueue(@Nullable List<Registration<T>> listeners, Consumer<T> notify) {
        if (listeners == null || listeners.isEmpty()) {
            return;
        }
        var snapshot = List.copyOf(listeners);
        pending.addLast(() -> {
            for (var entry : snapshot) {
                notify.accept(entry.listener());
            }
        });
    }

    /// The outermost writer drains the queue. A callback failure propagates to
    /// that writer and clears any remaining work from this notification.
    public void deliver() {
        if (delivering || pending.isEmpty()) {
            return;
        }
        delivering = true;
        try {
            while (!pending.isEmpty()) {
                pending.removeFirst().run();
            }
        } finally {
            pending.clear();
            delivering = false;
        }
    }
}
