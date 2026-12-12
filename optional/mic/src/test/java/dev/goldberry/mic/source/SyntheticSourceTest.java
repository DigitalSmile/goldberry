package dev.goldberry.mic.source;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.FloatBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// The synthetic source and its signals: the same frames however it is
/// advanced, which is what a golden image of a meter relies on.
@DisplayName("SyntheticSource")
class SyntheticSourceTest {

    private static List<float[]> record(SyntheticSource source, Duration... steps) throws Exception {
        var blocks = new ArrayList<float[]>();
        try (var _ = source.onSamples(block -> blocks.add(block.copy()))) {
            for (var step : steps) {
                source.advance(step);
            }
        }
        return blocks;
    }

    @Test
    @DisplayName("closing one sample subscription twice leaves a second copy active")
    void duplicateSamples() throws Exception {
        var source = new SyntheticSource(SampleFormat.VOICE, Signal.silence(), 480);
        var positions = new ArrayList<Long>();
        SampleListener listener = block -> positions.add(block.position());
        var first = source.onSamples(listener);
        try (var _ = source.onSamples(listener)) {
            first.close();
            first.close();
            source.advance(Duration.ofMillis(10));
        }
        source.advance(Duration.ofMillis(10));
        assertEquals(List.of(0L), positions);
    }

    @Test
    @DisplayName("delivers whole blocks only, carrying the remainder to the next advance")
    void wholeBlocks() throws Exception {
        var source = new SyntheticSource(SampleFormat.VOICE, Signal.tone(1_000, 0.5), 480);
        var once = record(source, Duration.ofMillis(25));
        var later = record(source, Duration.ofMillis(5));
        assertAll(
                () -> assertEquals(2, once.size()),
                () -> assertEquals(1, later.size(), "the 5 ms left over and 5 ms more make a block"),
                () -> assertEquals(1_440, source.position()));
    }

    @Test
    @DisplayName("gives the same frames however the time is cut up")
    void deterministic() throws Exception {
        var signal = Signal.mix(Signal.tone(440, 0.3), new Signal.Noise(0.1, 42));
        var whole = record(new SyntheticSource(SampleFormat.VOICE, signal, 480), Duration.ofMillis(40));
        var pieces = record(
                new SyntheticSource(SampleFormat.VOICE, signal, 480),
                Duration.ofMillis(7),
                Duration.ofMillis(13),
                Duration.ofMillis(20));
        assertEquals(whole.size(), pieces.size());
        for (var index = 0; index < whole.size(); index++) {
            assertArrayEquals(whole.get(index), pieces.get(index), "block " + index);
        }
    }

    @Test
    @DisplayName("ten one-millisecond steps deliver the same 441 frames as one ten-millisecond step")
    void fractionalFrames() throws Exception {
        var format = new SampleFormat(44_100, 1);
        var signal = Signal.tone(440, 0.3);
        var whole = record(new SyntheticSource(format, signal, 441), Duration.ofMillis(10));
        var pieces = record(
                new SyntheticSource(format, signal, 441),
                Collections.nCopies(10, Duration.ofMillis(1)).toArray(Duration[]::new));
        assertEquals(1, pieces.size());
        assertArrayEquals(whole.getFirst(), pieces.getFirst());
    }

    @Test
    @DisplayName("block timestamps use the total frame count even when a block lasts fractional nanoseconds")
    void blockTimes() throws Exception {
        var source = new SyntheticSource(new SampleFormat(44_100, 1), Signal.silence(), 147);
        var times = new ArrayList<Long>();
        try (var _ = source.onSamples(block -> times.add(block.nanoTime()))) {
            assertEquals(441, source.advance(Duration.ofMillis(10)));
        }
        assertEquals(List.of(3_333_333L, 6_666_666L, 10_000_000L), times);
    }

    @Test
    @DisplayName("a rejected step preserves elapsed time and delivered frames")
    void negativeStep() {
        var source = SyntheticSource.of(Signal.silence());
        assertEquals(0, source.advance(Duration.ofMillis(5)));
        assertThrows(IllegalArgumentException.class, () -> source.advance(Duration.ofMillis(-5)));
        assertThrows(ArithmeticException.class, () -> source.advance(Duration.ofNanos(Long.MAX_VALUE)));
        assertEquals(0, source.position());
        assertEquals(480, source.advance(Duration.ofMillis(5)));
        assertEquals(480, source.position());
    }

    @Test
    @DisplayName("a tone peaks at its amplitude and repeats each period; every channel carries it")
    void tone() throws Exception {
        var stereo = new SampleFormat(48_000, 2);
        var source = new SyntheticSource(stereo, Signal.tone(1_000, 0.25), 48);
        var block = record(source, Duration.ofMillis(1)).getFirst();
        assertAll(
                () -> assertEquals(0f, block[0], 1e-6),
                () -> assertEquals(0.25f, block[2 * 12], 1e-6, "a quarter period in"),
                () -> assertEquals(block[2 * 12], block[2 * 12 + 1], "the right channel is the left"),
                () -> assertEquals(
                        0.25f,
                        Signal.tone(1_000, 0.25).valueAt(48 * 3_600_000L + 12, 48_000),
                        1e-5,
                        "an hour in, the phase is as precise"));
    }

    @Test
    @DisplayName("noise depends on its seed alone, and a clip plays once or loops")
    void noiseAndClip() {
        var noise = new Signal.Noise(1, 7);
        var clip = new Signal.Clip(new float[] {0.1f, 0.2f}, false);
        var loop = new Signal.Clip(new float[] {0.1f, 0.2f}, true);
        assertAll(
                () -> assertEquals(noise.valueAt(99, 48_000), new Signal.Noise(1, 7).valueAt(99, 48_000)),
                () -> assertNotEquals(noise.valueAt(99, 48_000), new Signal.Noise(1, 8).valueAt(99, 48_000)),
                () -> assertEquals(0f, clip.valueAt(2, 48_000)),
                () -> assertEquals(0.1f, loop.valueAt(2, 48_000)),
                () -> assertEquals(clip, new Signal.Clip(new float[] {0.1f, 0.2f}, false)),
                () -> assertEquals(0f, Signal.silence().valueAt(5, 48_000)));
    }

    @Test
    @DisplayName("plays a new signal from the next block, without starting over")
    void play() throws Exception {
        var source = new SyntheticSource(SampleFormat.VOICE, Signal.silence(), 480);
        record(source, Duration.ofMillis(10));
        source.play(Signal.tone(100, 1));
        var block = record(source, Duration.ofMillis(10)).getFirst();
        assertEquals(Signal.tone(100, 1).valueAt(480, 48_000), block[0]);
    }

    @Test
    @DisplayName("each block view is read-only and spans exactly the supplied frames from zero")
    void sampleViews() {
        var buffer = FloatBuffer.allocate(8).position(2);
        var block = new SampleBlock(buffer, new SampleFormat(48_000, 2), 2, 0, 0);
        buffer.limit(1);
        var view = block.samples();
        assertTrue(view.isReadOnly());
        assertEquals(0, view.position());
        assertEquals(4, view.capacity());
        view.get();
        assertEquals(4, block.samples().remaining());
    }

    @Test
    @DisplayName("refuses a block of no frames, a tone of no frequency, and a block past its buffer")
    void refuses() {
        assertThrows(
                IllegalArgumentException.class, () -> new SyntheticSource(SampleFormat.VOICE, Signal.silence(), 0));
        assertThrows(IllegalArgumentException.class, () -> Signal.tone(0, 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SampleBlock(FloatBuffer.allocate(3), new SampleFormat(48_000, 2), 2, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SampleBlock(FloatBuffer.allocate(4), new SampleFormat(48_000, 2), 1 << 30, 0, 0));
    }
}
