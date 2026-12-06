package dev.goldberry.natives.sdl.audio;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.layout.Layouts;
import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlSubsystem;
import dev.goldberry.natives.sdl.media.calls.SdlAudioCalls;

/// One SDL audio stream on the default playback device, fed interleaved 32-bit
/// float: `goldberry-media`'s audio sink.
///
/// The media module uses this wrapper from the audio package it shares with
/// the microphone module. SDL copies samples from the direct [ByteBuffer] and
/// reports queue lengths in frames.
///
/// A stream acquires a reference to SDL's audio subsystem and releases it on
/// [#close()]. Wait for other caller threads to finish using the stream before
/// closing it.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public final class SdlAudioStream implements AutoCloseable {

    private static final class Holder {
        private static final SdlAudioCalls CALLS =
                SdlAudioCalls.bind(NativeLibrary.get().lookup());
    }

    private final SdlAudioCalls calls;
    private final MemorySegment stream;
    private final int sampleRate;
    private final int channels;
    private final boolean ownsSubsystem;
    private boolean closed;

    private SdlAudioStream(
            SdlAudioCalls calls, MemorySegment stream, int sampleRate, int channels, boolean ownsSubsystem) {
        this.calls = calls;
        this.stream = stream;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.ownsSubsystem = ownsSubsystem;
    }

    /// Whether the library for desktop playback is installed, without opening a device.
    public static boolean isAvailable() {
        return NativeLibrary.isAvailable();
    }

    /// Opens a stream of `sampleRate` Hz and `channels` channels on the default
    /// playback device, paused.
    ///
    /// @throws SdlException when SDL has no audio device to open, or refuses the
    ///                      format
    public static SdlAudioStream open(int sampleRate, int channels) {
        return open(sampleRate, channels, true);
    }

    /// Opens a paused stream against a caller-owned audio subsystem reference.
    /// The caller keeps that reference alive until the stream has closed.
    public static SdlAudioStream openOnActiveSubsystem(int sampleRate, int channels) {
        return open(sampleRate, channels, false);
    }

    private static SdlAudioStream open(int sampleRate, int channels, boolean ownsSubsystem) {
        if (sampleRate <= 0 || channels <= 0) {
            throw new IllegalArgumentException("rate " + sampleRate + ", channels " + channels);
        }
        var sdl = Sdl.get();
        if (ownsSubsystem) {
            sdl.initializeSubsystems(List.of(SdlSubsystem.AUDIO));
        }
        try (var arena = Arena.ofConfined()) {
            var calls = Holder.CALLS;
            var spec = arena.allocate(Layouts.SDL_AUDIO_SPEC.layout());
            spec.set(JAVA_INT, Layouts.SDL_AUDIO_SPEC.offsetOf("format"), SdlAudioCalls.SDL_AUDIO_F32);
            spec.set(JAVA_INT, Layouts.SDL_AUDIO_SPEC.offsetOf("channels"), channels);
            spec.set(JAVA_INT, Layouts.SDL_AUDIO_SPEC.offsetOf("freq"), sampleRate);
            var stream = calls.openAudioDeviceStream()
                    .call(
                            SdlAudioCalls.SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK,
                            spec,
                            MemorySegment.NULL,
                            MemorySegment.NULL);
            if (stream.equals(MemorySegment.NULL)) {
                throw new SdlException("SDL_OpenAudioDeviceStream", sdl.lastError());
            }
            return new SdlAudioStream(calls, stream, sampleRate, channels, ownsSubsystem);
        } catch (RuntimeException | Error failure) {
            if (ownsSubsystem) {
                try {
                    sdl.quitSubsystems(List.of(SdlSubsystem.AUDIO));
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /// The rate the stream is fed at.
    public int sampleRate() {
        return sampleRate;
    }

    /// The channel count the stream is fed with.
    public int channels() {
        return channels;
    }

    /// Queues the samples between `samples`' position and limit: interleaved f32,
    /// a whole number of frames. SDL copies them; the buffer is the caller's again
    /// when this returns.
    ///
    /// @throws IllegalArgumentException when the buffer is not direct, or does not
    ///                                  hold whole frames
    public void put(ByteBuffer samples) {
        Objects.requireNonNull(samples, "samples");
        if (!samples.isDirect()) {
            throw new IllegalArgumentException("SDL reads native memory: pass a direct buffer");
        }
        var frame = channels * Float.BYTES;
        if (samples.remaining() % frame != 0) {
            throw new IllegalArgumentException(
                    samples.remaining() + " bytes is not a whole number of " + channels + "-channel frames");
        }
        ensureOpen();
        var data = MemorySegment.ofBuffer(samples);
        check("SDL_PutAudioStreamData", calls.putAudioStreamData().call(stream, data, samples.remaining()));
    }

    /// Frames put and not yet played.
    public long queuedFrames() {
        ensureOpen();
        var bytes = calls.getAudioStreamQueued().call(stream);
        return bytes < 0 ? 0 : bytes / ((long) channels * Float.BYTES);
    }

    /// Drops everything queued.
    public void clear() {
        ensureOpen();
        check("SDL_ClearAudioStream", calls.clearAudioStream().call(stream));
    }

    /// Starts or resumes the device.
    public void resume() {
        ensureOpen();
        check("SDL_ResumeAudioStreamDevice", calls.resumeAudioStreamDevice().call(stream));
    }

    /// Pauses the device, keeping what is queued.
    public void pause() {
        ensureOpen();
        check("SDL_PauseAudioStreamDevice", calls.pauseAudioStreamDevice().call(stream));
    }

    /// Linear gain applied by SDL, 0 and up.
    public void gain(float gain) {
        ensureOpen();
        check("SDL_SetAudioStreamGain", calls.setAudioStreamGain().call(stream, gain));
    }

    /// Plays the input `ratio` times as fast, by resampling it, so the pitch moves
    /// with the speed. SDL takes 0.01 to 100.
    public void frequencyRatio(float ratio) {
        ensureOpen();
        check(
                "SDL_SetAudioStreamFrequencyRatio",
                calls.setAudioStreamFrequencyRatio().call(stream, ratio));
    }

    /// Closes the stream and its device, and releases any audio subsystem reference it owns.
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            calls.destroyAudioStream().call(stream);
        } finally {
            if (ownsSubsystem) {
                Sdl.get().quitSubsystems(List.of(SdlSubsystem.AUDIO));
            }
        }
    }

    private synchronized void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("audio stream closed");
        }
    }

    private static void check(String function, boolean ok) {
        if (!ok) {
            throw new SdlException(function, Sdl.get().lastError());
        }
    }
}
