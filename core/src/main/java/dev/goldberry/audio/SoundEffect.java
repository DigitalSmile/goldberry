package dev.goldberry.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/// An immutable mono PCM clip of at most one second, ready to play with [SoundEffects].
/// The clip keeps its own samples and can be reused by any player.
///
/// Read more: [Application lifecycle](https://goldberry.dev/docs/guide/windows.html#the-lifecycle).
public final class SoundEffect {

    /// Samples per second in a clip.
    public static final int SAMPLE_RATE = 48_000;

    private final ByteBuffer pcm;

    private SoundEffect(ByteBuffer pcm) {
        this.pcm = pcm.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }

    /// Takes a copy of the mono samples at [#SAMPLE_RATE] Hz.
    ///
    /// @throws IllegalArgumentException if the clip is empty, exceeds one second,
    ///         or contains a sample outside `[-1, 1]`
    public static SoundEffect mono(float... samples) {
        if (samples.length == 0 || samples.length > SAMPLE_RATE) {
            throw new IllegalArgumentException("a sound effect needs 1 to " + SAMPLE_RATE + " samples");
        }
        var pcm = ByteBuffer.allocateDirect(samples.length * Float.BYTES).order(ByteOrder.nativeOrder());
        for (float sample : samples) {
            if (!Float.isFinite(sample) || Math.abs(sample) > 1f) {
                throw new IllegalArgumentException("sound samples must be finite and between -1 and 1");
            }
            pcm.putFloat(sample);
        }
        return new SoundEffect(pcm.flip());
    }

    /// The number of mono PCM frames in this clip.
    public int frameCount() {
        return pcm.remaining() / Float.BYTES;
    }

    ByteBuffer pcm() {
        return pcm.duplicate().order(ByteOrder.nativeOrder());
    }
}
