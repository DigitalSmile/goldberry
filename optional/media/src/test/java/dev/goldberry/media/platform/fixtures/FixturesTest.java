package dev.goldberry.media.platform.fixtures;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.MemorySegment;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import dev.goldberry.media.codec.AudioFrame;
import dev.goldberry.media.codec.Decoder;
import dev.goldberry.media.codec.Packet;
import dev.goldberry.media.codec.Received;
import dev.goldberry.media.codec.SampleFormat;

@Timeout(10)
class FixturesTest {

    private static final String CLIP = "clip-hevc.mp4";

    private static final class Stub implements Decoder {
        private Received next;
        private final Received afterEnd;

        Stub(Received next, Received afterEnd) {
            this.next = next;
            this.afterEnd = afterEnd;
        }

        @Override
        public boolean send(Packet packet) {
            return true;
        }

        @Override
        public void sendEnd() {
            next = afterEnd;
        }

        @Override
        public Received receive() {
            return next;
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }

    private static void rejects(String reason, Executable action) {
        var failure = assertThrows(AssertionError.class, action);
        assertTrue(failure.getMessage().contains(reason), failure.getMessage());
    }

    @Test
    void warmUpNeedsEveryPacket() {
        try (var demuxer = Fixtures.demux(CLIP)) {
            var ended = new Stub(Received.ENDED, Received.ENDED);
            rejects("ended before", () -> Fixtures.warmUp(demuxer, ended, 7));
            var hungry = new Stub(Received.NEEDS_INPUT, Received.NEEDS_INPUT);
            rejects("fixture ran out", () -> Fixtures.warmUp(demuxer, hungry, 100));
        }
    }

    @Test
    void boundsOutputWithoutProgress() {
        var audio = new AudioFrame(SampleFormat.F32, 48_000, 1, 0, List.of(MemorySegment.NULL), 0);
        var stuck = new Stub(new Received.Decoded(audio), Received.ENDED);
        try (var demuxer = Fixtures.demux(CLIP)) {
            rejects("too many frames", () -> Fixtures.warmUp(demuxer, stuck, 7));
        }
    }

    @Test
    void sendsEndOnlyOnce() {
        var hungry = new Stub(Received.NEEDS_INPUT, Received.NEEDS_INPUT);
        rejects("input after the end marker", () -> Fixtures.replayVideo(CLIP, _ -> hungry));
    }

    @Test
    void rejectsEmptyReplay() {
        var ended = new Stub(Received.ENDED, Received.ENDED);
        rejects("ended before", () -> Fixtures.replayVideo(CLIP, _ -> ended));
        var empty = new Stub(Received.NEEDS_INPUT, Received.ENDED);
        rejects("no frames", () -> Fixtures.replayVideo(CLIP, _ -> empty));
    }
}
