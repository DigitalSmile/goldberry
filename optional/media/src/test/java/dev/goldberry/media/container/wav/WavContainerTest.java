package dev.goldberry.media.container.wav;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.media.MediaError;
import dev.goldberry.media.MediaException;
import dev.goldberry.media.Wav;
import dev.goldberry.media.container.ClipFixtures;
import dev.goldberry.media.container.Containers;
import dev.goldberry.media.io.MemoryIO;

class WavContainerTest {

    private static MemoryIO pipe(byte[] wav) {
        var io = new MemoryIO(wav);
        io.seekable = false;
        io.sizeKnown = false;
        io.chunk = 1024;
        return io;
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void streamsWholeFramesAcrossShortReads(int unknownSize) {
        var frames = WavContainer.FRAMES_PER_PACKET;
        var wav = Wav.sine(48_000, 1, frames + 23, 440, 12_000);
        ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN).putInt(40, unknownSize);
        var split = 44 + frames * 2;
        // The last byte starts a frame the writer never finished.
        var io = pipe(Arrays.copyOf(wav, wav.length + 1));
        try (var container = Containers.open(ClipFixtures.source("live.wav"), io)) {
            try (var first = container.read()) {
                assertNotNull(first);
                assertEquals(0, first.pts());
                assertEquals(frames, first.duration());
                assertArrayEquals(
                        Arrays.copyOfRange(wav, 44, split), first.data().toArray(ValueLayout.JAVA_BYTE));
            }
            try (var last = container.read()) {
                assertNotNull(last);
                assertEquals(frames, last.pts());
                assertEquals(23, last.duration());
                var tail = Arrays.copyOfRange(wav, split, wav.length);
                assertArrayEquals(tail, last.data().toArray(ValueLayout.JAVA_BYTE));
            }
            assertNull(container.read());
        }
    }

    @Test
    void skipsPaddedMetadataAndFormatExtensionsAcrossReads() {
        var wav = Wav.sine(48_000, 1, 32, 440, 12_000);
        var buffer = ByteBuffer.allocate(wav.length + 2048 + 8 + 2048).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(wav, 0, 36).putInt(16, 16 + 2047);
        buffer.position(36 + 2048);
        buffer.put("JUNK".getBytes(StandardCharsets.US_ASCII)).putInt(2047);
        buffer.position(buffer.position() + 2048);
        buffer.put(wav, 36, wav.length - 36).putInt(4, buffer.capacity() - 8);
        try (var container = Containers.open(ClipFixtures.source("extra.wav"), pipe(buffer.array()));
                var packet = container.read()) {
            assertNotNull(packet);
            assertArrayEquals(
                    Arrays.copyOfRange(wav, 44, wav.length), packet.data().toArray(ValueLayout.JAVA_BYTE));
            assertNull(container.read());
        }
    }

    @Test
    void formatPaddingCannotCompleteAShortFormatChunk() {
        var wav = Wav.silence(48_000, 1, 32);
        ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN).putInt(16, 15);
        var failure =
                assertThrows(MediaException.class, () -> Containers.open(ClipFixtures.source("short.wav"), pipe(wav)));
        assertInstanceOf(MediaError.InvalidData.class, failure.error());
    }

    @Test
    void truncatedKnownLengthIsStillInvalid() {
        var wav = Wav.silence(48_000, 1, 1024);
        var io = pipe(Arrays.copyOf(wav, wav.length - 1));
        try (var container = Containers.open(ClipFixtures.source("truncated.wav"), io)) {
            var failure = assertThrows(MediaException.class, container::read);
            assertInstanceOf(MediaError.InvalidData.class, failure.error());
        }
    }
}
