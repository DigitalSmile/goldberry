package dev.goldberry.media.platform.windows.decoder;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.media.platform.windows.ffm.MfPlat;
import dev.goldberry.media.platform.windows.ffm.MfTransform;

@DisplayName("Media Foundation decoder structs")
class MediaFoundationStructsTest {

    @Nested
    @DisplayName("Structs and times")
    class StructsTest {

        @Test
        @DisplayName("the x64 struct layouts are the SDK's sizes and offsets")
        void layouts() {
            var data = MfTransform.OUTPUT_DATA_BUFFER;
            assertEquals(32, data.byteSize());
            assertEquals(0, data.byteOffset(groupElement("dwStreamID")));
            assertEquals(8, MfTransform.OUTPUT_SAMPLE);
            assertEquals(16, MfTransform.OUTPUT_STATUS);
            assertEquals(24, MfTransform.OUTPUT_EVENTS);
            assertEquals(12, MfTransform.OUTPUT_STREAM_INFO.byteSize());
            assertEquals(32, MfPlat.REGISTER_TYPE_INFO.byteSize());
            assertEquals(16, MfPlat.REGISTER_TYPE_INFO.byteOffset(groupElement("guidSubtype")));
            assertEquals(16, PictureLayout.VIDEO_AREA.byteSize());
        }

        @Test
        @DisplayName("the caller allocates output unless the MFT provides it or can")
        void allocation() {
            assertTrue(new MfTransform.StreamInfo(0, 1000, 16).callerAllocates());
            assertTrue(new MfTransform.StreamInfo(0x7, 1000, 16).callerAllocates());
            assertFalse(new MfTransform.StreamInfo(MfTransform.OUTPUT_STREAM_PROVIDES_SAMPLES, 0, 0).callerAllocates());
            assertFalse(
                    new MfTransform.StreamInfo(MfTransform.OUTPUT_STREAM_CAN_PROVIDE_SAMPLES, 0, 0).callerAllocates());
        }

        @Test
        @DisplayName("times cross in 100-nanosecond units")
        void times() {
            assertEquals(10_000_000L, Transform.toHundredNanos(1_000_000_000L));
            assertEquals(333_666L, Transform.toHundredNanos(33_366_667L));
            assertEquals(-1, Transform.toHundredNanos(-1));
            assertEquals(1_000_000_000L, Transform.fromHundredNanos(10_000_000L));
        }
    }
}
