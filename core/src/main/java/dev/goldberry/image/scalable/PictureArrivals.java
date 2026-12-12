package dev.goldberry.image.scalable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;

import dev.goldberry.bind.Subscription;
import dev.goldberry.bind.internal.Registration;
import dev.goldberry.log.Logs;

/// How many pictures have arrived since the process started, and who is told
/// when one more does: a picture a stylesheet named, decoded, or a raster of a
/// scalable image, drawn for a size.
///
/// A retained render tree remembers the number it last painted a box at, so a
/// box that draws a picture is painted again when the number moves although the
/// box itself has not. A window listens, and asks for a frame.
public final class PictureArrivals {

    private static final Logger LOG = Logs.of(PictureArrivals.class);
    private static final AtomicLong GENERATION = new AtomicLong();

    private static final List<Registration<Runnable>> LISTENERS = new CopyOnWriteArrayList<>();

    private PictureArrivals() {}

    /// The number of arrivals so far.
    public static long generation() {
        return GENERATION.get();
    }

    /// One more picture has arrived: the number moves and every listener runs,
    /// on the calling thread.
    public static void arrived() {
        GENERATION.incrementAndGet();
        for (var entry : LISTENERS) {
            try {
                entry.listener().run();
            } catch (RuntimeException e) {
                LOG.warn("A picture arrival listener failed", e);
            }
        }
    }

    /// Runs `listener` on every arrival, until the answer is closed.
    public static Subscription onArrival(Runnable listener) {
        return Registration.add(LISTENERS, listener);
    }
}
