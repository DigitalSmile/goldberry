package dev.goldberry.mic.source;

/// The shape of a stream of samples: how many frames a second, and how many
/// channels to a frame. Samples are always 32-bit float, interleaved, nominally
/// between -1 and 1.
///
/// @param sampleRate frames a second
/// @param channels   samples to a frame
///
/// Read more: [Microphone](https://goldberry.dev/docs/components/microphone.html).
public record SampleFormat(int sampleRate, int channels) {

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /// 48 kHz mono: what a voice is recorded at, and the rate every desktop's
    /// mixer runs at.
    public static final SampleFormat VOICE = new SampleFormat(48_000, 1);

    public SampleFormat {
        if (sampleRate < 8_000 || sampleRate > 384_000) {
            throw new IllegalArgumentException("a rate of " + sampleRate + " Hz");
        }
        if (channels < 1 || channels > 8) {
            throw new IllegalArgumentException(channels + " channels");
        }
    }

    /// The whole frames in `nanos` nanoseconds, truncated toward zero.
    public long framesIn(long nanos) {
        return convert(nanos, NANOS_PER_SECOND, sampleRate);
    }

    /// How long `frames` frames last, in nanoseconds truncated toward zero.
    ///
    /// @throws ArithmeticException if the nanosecond count cannot fit in a `long`
    public long nanosOf(long frames) {
        return convert(frames, sampleRate, NANOS_PER_SECOND);
    }

    private static long convert(long count, long fromRate, long toRate) {
        // Only the subsecond remainder needs multiplying before division.
        var whole = Math.multiplyExact(count / fromRate, toRate);
        return Math.addExact(whole, count % fromRate * toRate / fromRate);
    }
}
