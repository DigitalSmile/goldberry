package dev.goldberry.media.platform.macos.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.HexFormat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("AudioToolbox packet and channel layouts")
class AudioToolboxLayoutTest {

    @Nested
    @DisplayName("AacCookie")
    class AacCookieTest {

        @Test
        @DisplayName("wraps an AudioSpecificConfig in the ES_Descriptor FFmpeg's audiotoolboxdec writes")
        void descriptor() {
            // AAC LC, 48 kHz, stereo.
            var cookie = AacCookie.of(new byte[] {0x11, (byte) 0x90});
            var expected = HexFormat.of()
                    .parseHex("03808080" + "1c" + "000000" // ES_Descriptor, 28 bytes: ES_ID and flags
                            + "04808080" + "14" + "40" + "15" + "0000000000000000000000" // DecoderConfig
                            + "05808080" + "02" + "1190"); // DecoderSpecificInfo: the config
            assertArrayEquals(expected, cookie);
        }

        @Test
        @DisplayName("refuses a configuration shorter than two bytes")
        void tooShort() {
            assertThrows(IllegalArgumentException.class, () -> AacCookie.of(new byte[] {0x11}));
        }
    }

    @Nested
    @DisplayName("ChannelLabels")
    class ChannelLabelsTest {

        @Test
        @DisplayName("mono and stereo need no remapping")
        void monoAndStereo() {
            assertEquals(0, ChannelLabels.forChannels(1).length);
            assertEquals(0, ChannelLabels.forChannels(2).length);
        }

        @Test
        @DisplayName("5.1 is FL FR FC LFE and the surround pair")
        void fivePointOne() {
            assertArrayEquals(new int[] {1, 2, 3, 4, 5, 6}, ChannelLabels.forChannels(6));
        }

        @ParameterizedTest(name = "{0} channels")
        @ValueSource(ints = {3, 4, 5, 6, 7, 8})
        @DisplayName("every count up to eight has one label per channel, each once")
        void oneLabelEach(int channels) {
            var labels = ChannelLabels.forChannels(channels);
            assertEquals(channels, labels.length);
            assertEquals(channels, Arrays.stream(labels).distinct().count());
        }

        @ParameterizedTest(name = "{0} channels")
        @ValueSource(ints = {0, 9, 24})
        @DisplayName("other counts are refused")
        void refused(int channels) {
            assertThrows(IllegalArgumentException.class, () -> ChannelLabels.forChannels(channels));
        }
    }
}
