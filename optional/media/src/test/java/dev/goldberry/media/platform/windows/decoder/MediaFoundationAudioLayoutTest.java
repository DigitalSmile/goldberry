package dev.goldberry.media.platform.windows.decoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HexFormat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.media.codec.Frame;

@DisplayName("Media Foundation audio formats and timing")
class MediaFoundationAudioLayoutTest {

    @Nested
    @DisplayName("AudioFormats")
    class AudioFormatsTest {

        @Test
        @DisplayName("the AAC user data is HEAACWAVEINFO's tail, then the AudioSpecificConfig")
        void userData() {
            var expected = HexFormat.of()
                    .parseHex(
                            "0000" // wPayloadType: raw
                                    + "fe00" // wAudioProfileLevelIndication: 0xFE, little-endian
                                    + "0000" // wStructType
                                    + "0000" // wReserved1
                                    + "00000000" // dwReserved2
                                    + "1190"); // AAC LC, 48 kHz, stereo
            assertArrayEquals(expected, AudioFormats.aacUserData(new byte[] {0x11, (byte) 0x90}));
            assertEquals(12, AudioFormats.HEAACWAVEINFO_TAIL);
            assertThrows(IllegalArgumentException.class, () -> AudioFormats.aacUserData(new byte[] {0x11}));
        }

        @ParameterizedTest(name = "{0}: {1} Hz, {2} channels")
        @CsvSource({
            "1190, 48000, 2", // AAC LC
            "1210, 44100, 2",
            "2b920800, 22050, 2", // HE-AAC, explicit: the core's rate
            "11b8, 48000, 8", // channel configuration 7 is 7.1
            "1180, 48000, 0", // configuration 0: a program config element
            "11, 0, 0", // too short
        })
        @DisplayName("reads the core rate and channels from an AudioSpecificConfig")
        void config(String hex, int rate, int channels) {
            assertEquals(
                    new AudioFormats.AacConfig(rate, channels),
                    AudioFormats.aacConfig(HexFormat.of().parseHex(hex)));
        }

        @Test
        @DisplayName("reads an escaped object type and an explicit rate")
        void escaped() {
            // Object type 31 + 0, frequency index 15, 24-bit rate, mono: 43 bits.
            var bits = (31L << 38) | (0L << 32) | (15L << 28) | (48_000L << 4) | 1L;
            var packed = bits << 5;
            var bytes = new byte[6];
            for (var i = 0; i < 6; i++) {
                bytes[i] = (byte) (packed >>> (40 - 8 * i));
            }
            assertEquals(new AudioFormats.AacConfig(48_000, 1), AudioFormats.aacConfig(bytes));
        }

        @Test
        @DisplayName("a channel mask has one bit per channel, in FFmpeg's order")
        void channelMask() {
            for (var channels = 1; channels <= 8; channels++) {
                assertEquals(channels, Integer.bitCount(AudioFormats.channelMask(channels)), channels + " channels");
            }
            assertEquals(0x3F, AudioFormats.channelMask(6), "FL FR FC LFE BL BR");
            assertEquals(0, AudioFormats.channelMask(9));
        }
    }

    @Nested
    @DisplayName("SampleClock")
    class SampleClockTest {

        @Test
        @DisplayName("times each chunk by the samples before it, from the first packet")
        void counts() {
            var clock = new SampleClock(48_000);
            assertEquals(Frame.NO_PTS, clock.next());
            assertFalse(clock.packet(Frame.NO_PTS, true));
            assertFalse(clock.packet(1_000_000_000L, true));
            assertEquals(1_000_000_000L, clock.advance(1024));
            assertEquals(1_000_000_000L + 1024 * 1_000_000_000L / 48_000, clock.advance(1024));
            // A packet a little off the count does not move it.
            assertFalse(clock.packet(1_050_000_000L, true));
            assertEquals(1_000_000_000L + 2048 * 1_000_000_000L / 48_000, clock.next());
        }

        @Test
        @DisplayName("a gap re-anchors it, but not while decoded samples wait")
        void gap() {
            var clock = new SampleClock(48_000);
            clock.packet(0, true);
            clock.advance(48_000);
            assertFalse(clock.packet(5_000_000_000L, false), "samples pending");
            assertEquals(1_000_000_000L, clock.next());
            assertTrue(clock.packet(5_000_000_000L, true));
            assertEquals(5_000_000_000L, clock.advance(10));
        }

        @Test
        @DisplayName("a reset waits for the next packet; a new rate keeps the time running")
        void resetAndRate() {
            var clock = new SampleClock(24_000);
            clock.packet(0, true);
            clock.advance(24_000);
            clock.rate(48_000);
            assertEquals(1_000_000_000L, clock.advance(48_000));
            assertEquals(2_000_000_000L, clock.next());
            clock.reset();
            assertEquals(Frame.NO_PTS, clock.next());
            clock.packet(600_000_000L, true);
            assertEquals(600_000_000L, clock.next());
            assertThrows(IllegalArgumentException.class, () -> new SampleClock(0));
        }
    }
}
