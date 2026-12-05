package dev.goldberry.media.picture;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;

/// A [PictureSource] an application pushes pictures into: a call's tiles, a
/// camera, frames decoded by a codec of its own.
///
/// ```java
/// var tile = new PushedPictures();
/// column.add(new PictureView(tile));
/// // on the network thread, for each decoded frame:
/// tile.push(new VideoPlanes(...));
/// ```
///
/// [#push] may be called from any thread, as often as frames arrive; a view
/// shows the newest and draws once per frame however many arrived in it. A
/// [VideoPicture] is drawn as it is; [VideoPlanes] are shown by the GPU where
/// the window has one, and converted to BGRA on the CPU where it has not.
///
/// **The borrowing rule** is [PictureSource]'s, and here it binds the
/// application: the bytes of a picture pushed must stay as they are until two
/// more pictures have been pushed after it. Three buffers used in turn keep it.
///
/// Read more: [`video-view`](https://goldberry.dev/docs/components/media.html#video-view).
public final class PushedPictures implements PictureSource {

    private static final Logger LOG = Logs.of(PushedPictures.class);

    private volatile @Nullable Picture shown;

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /// A source with nothing to show yet.
    public PushedPictures() {}

    /// Makes `picture` the one to show, and tells every view.
    public void push(Picture picture) {
        shown = Objects.requireNonNull(picture, "picture");
        notifyListeners();
    }

    /// Shows nothing again: a call's tile whose camera was turned off.
    public void clear() {
        shown = null;
        notifyListeners();
    }

    private void notifyListeners() {
        for (var listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                LOG.warn("a picture listener failed", e);
            }
        }
    }

    @Override
    public Optional<Picture> shownPicture() {
        return Optional.ofNullable(shown);
    }

    @Override
    public AutoCloseable onPicture(Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
