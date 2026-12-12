package dev.goldberry.camera.backend;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.bind.internal.Registration;
import dev.goldberry.camera.CameraStatus;
import dev.goldberry.log.Logs;
import dev.goldberry.media.picture.Picture;

/// What every camera keeps for the views over it: the picture shown, the
/// status, and who to tell when either changes. Shared by a device's camera
/// and a synthetic one.
///
/// Safe from any thread. A final status is never left.
public final class CameraFeed {

    private static final Logger LOG = Logs.of(CameraFeed.class);

    private final List<Registration<Runnable>> pictureListeners = new CopyOnWriteArrayList<>();
    private final List<Registration<Consumer<? super CameraStatus>>> statusListeners = new CopyOnWriteArrayList<>();
    private final ArrayDeque<Runnable> statusChanges = new ArrayDeque<>();
    private volatile @Nullable Picture shown;
    private volatile CameraStatus status;

    /// A feed in `status`, showing nothing yet.
    public CameraFeed(CameraStatus status) {
        this.status = Objects.requireNonNull(status, "status");
    }

    /// The picture to show, or empty before the first.
    public Optional<Picture> shown() {
        return Optional.ofNullable(shown);
    }

    /// Shows `picture`, and tells every picture listener.
    public void show(Picture picture) {
        shown = Objects.requireNonNull(picture, "picture");
        for (var entry : pictureListeners) {
            try {
                entry.listener().run();
            } catch (RuntimeException e) {
                LOG.warn("a picture listener failed", e);
            }
        }
    }

    /// The status now.
    public CameraStatus status() {
        return status;
    }

    /// Moves to `next` and tells every status listener, unless the status is
    /// already `next` or final.
    ///
    /// @return whether it moved
    public boolean change(CameraStatus next) {
        Objects.requireNonNull(next, "next");
        Runnable delivery;
        synchronized (this) {
            if (status.isFinal() || status.equals(next)) {
                return false;
            }
            status = next;
            var listeners = List.copyOf(statusListeners);
            delivery = () -> notifyStatus(next, listeners);
            statusChanges.addLast(delivery);
            // Leave the active delivery at the head while callbacks run outside the lock.
            if (statusChanges.size() > 1) {
                return true;
            }
        }
        try {
            do {
                delivery.run();
                synchronized (this) {
                    statusChanges.removeFirst();
                    delivery = statusChanges.peekFirst();
                }
            } while (delivery != null);
        } catch (RuntimeException | Error failure) {
            synchronized (this) {
                statusChanges.clear();
            }
            throw failure;
        }
        return true;
    }

    private static void notifyStatus(CameraStatus next, List<Registration<Consumer<? super CameraStatus>>> listeners) {
        for (var entry : listeners) {
            try {
                entry.listener().accept(next);
            } catch (RuntimeException e) {
                LOG.warn("a status listener failed", e);
            }
        }
    }

    /// Tells `listener` of each picture until the subscription is closed.
    public AutoCloseable onPicture(Runnable listener) {
        return Registration.add(pictureListeners, listener);
    }

    /// Tells `listener` of each status until the subscription is closed.
    public AutoCloseable onStatus(Consumer<? super CameraStatus> listener) {
        return Registration.add(statusListeners, listener);
    }
}
