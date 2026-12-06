package dev.goldberry.audio;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlSubsystem;
import dev.goldberry.natives.sdl.audio.SdlAudioStream;

/// Plays short PCM clips on the default desktop output. The player opens its
/// audio stream lazily, on a dedicated virtual thread. Create the player on the
/// application's main thread and close it there during shutdown.
///
/// ```java
/// try (var sounds = new SoundEffects()) {
///     // Use sounds.play(click) from the application's button action.
///     Goldberry.launch(application);
/// }
/// ```
///
/// Calls to [#play] are safe from any thread. Sounds play in submission order
/// on one stream. If the device is unavailable or playback falls behind,
/// individual cues may be dropped.
///
/// Read more: [Application lifecycle](https://goldberry.dev/docs/guide/windows.html#the-lifecycle).
public final class SoundEffects implements AutoCloseable {

    private static final Logger LOG = Logs.of(SoundEffects.class);

    private final Supplier<? extends @Nullable Output> open;
    private final Runnable release;
    private final ArrayBlockingQueue<SoundEffect> pending = new ArrayBlockingQueue<>(4);
    private final CompletableFuture<@Nullable Void> stopped = new CompletableFuture<>();
    private final Thread worker;
    private final Thread owner = Thread.currentThread();
    private @Nullable Output output;
    private boolean started;
    private boolean closed;

    /// Creates a player on the application's main thread without opening an
    /// audio device. If the desktop audio subsystem cannot start, the player
    /// stays silent.
    public SoundEffects() {
        this(acquireAudio());
    }

    SoundEffects(Supplier<? extends @Nullable Output> open) {
        this(new Audio(open, () -> {}));
    }

    private SoundEffects(Audio audio) {
        open = audio.open();
        release = audio.release();
        worker = Thread.ofVirtual().name(SoundEffects.class.getSimpleName()).unstarted(this::run);
    }

    /// Submits `effect` without waiting for the audio device. A full input
    /// queue or a closed player returns `false`. A `true` result reports
    /// submission only.
    public synchronized boolean play(SoundEffect effect) {
        Objects.requireNonNull(effect, "effect");
        if (closed || stopped.isDone() || !pending.offer(effect)) {
            return false;
        }
        if (!started) {
            worker.start();
            started = true;
        }
        return true;
    }

    /// Discards pending sounds and waits for the worker to release its stream.
    /// Call on the thread that created the player. Repeated calls have no effect.
    @Override
    public void close() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("close sound effects on the thread that created them");
        }
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            pending.clear();
            if (started) {
                worker.interrupt();
            } else {
                stopped.complete(null);
            }
        }
        stopped.join();
        release.run();
    }

    private void run() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                write(pending.take());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                if (output != null) {
                    output.close();
                }
            } finally {
                stopped.complete(null);
            }
        }
    }

    private void write(SoundEffect effect) {
        try {
            if (output == null) {
                output = open.get();
            }
            if (output != null && output.queuedFrames() + effect.frameCount() <= SoundEffect.SAMPLE_RATE) {
                output.put(effect.pcm());
            }
        } catch (SdlException e) {
            var failed = output;
            output = null;
            if (failed != null) {
                failed.close();
            }
            LOG.debug("could not play a UI sound: {}", e.getMessage());
        }
    }

    private static Audio acquireAudio() {
        if (SdlAudioStream.isAvailable()) {
            try {
                var sdl = Sdl.get();
                var audio = List.of(SdlSubsystem.AUDIO);
                sdl.initializeSubsystems(audio);
                return new Audio(SdlOutput::open, () -> sdl.quitSubsystems(audio));
            } catch (SdlException e) {
                LOG.debug("could not initialize UI audio: {}", e.getMessage());
            }
        }
        return new Audio(() -> null, () -> {});
    }

    private record Audio(Supplier<? extends @Nullable Output> open, Runnable release) {}

    interface Output extends AutoCloseable {

        long queuedFrames();

        void put(ByteBuffer pcm);

        @Override
        void close();
    }

    private record SdlOutput(SdlAudioStream stream) implements Output {

        // shortcut: the pinned SDL resampler needs at most seven look-ahead frames, use a flush binding if that
        // changes.
        private static final ByteBuffer SILENCE =
                ByteBuffer.allocateDirect(8 * Float.BYTES).asReadOnlyBuffer();

        static SdlOutput open() {
            var stream = SdlAudioStream.openOnActiveSubsystem(SoundEffect.SAMPLE_RATE, 1);
            try {
                stream.resume();
                return new SdlOutput(stream);
            } catch (SdlException e) {
                stream.close();
                throw e;
            }
        }

        @Override
        public long queuedFrames() {
            return stream.queuedFrames();
        }

        @Override
        public void put(ByteBuffer pcm) {
            stream.put(pcm);
            stream.put(SILENCE.duplicate());
        }

        @Override
        public void close() {
            stream.close();
        }
    }
}
