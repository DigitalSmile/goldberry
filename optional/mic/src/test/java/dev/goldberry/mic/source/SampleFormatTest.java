package dev.goldberry.mic.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SampleFormatTest {

    @Test
    @DisplayName("long recordings convert in either direction without overflowing intermediate products")
    void longRecording() {
        var nanos = Duration.ofHours(60).plusMillis(1).toNanos();
        var frames = 10_368_000_048L;
        assertEquals(frames, SampleFormat.VOICE.framesIn(nanos));
        assertEquals(nanos, SampleFormat.VOICE.nanosOf(frames));
    }

    @Test
    @DisplayName("only a result outside the nanosecond range overflows")
    void nanosecondLimit() {
        var format = new SampleFormat(384_000, 2);
        var last = format.framesIn(Long.MAX_VALUE);
        assertEquals(3_541_774_862_152_233L, last);
        assertEquals(9_223_372_036_854_773_437L, format.nanosOf(last));
        assertThrows(ArithmeticException.class, () -> format.nanosOf(last + 1));
        assertThrows(ArithmeticException.class, () -> format.nanosOf(Long.MAX_VALUE));
    }
}
