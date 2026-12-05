package dev.goldberry.media.platform.windows;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("Media Foundation results and struct layouts")
class SmallPartsTest {

    @Nested
    @DisplayName("HResult")
    class HResultTest {

        @Test
        @DisplayName("names a code as the SDK headers do, with its value in hexadecimal")
        void describe() {
            assertEquals(
                    "MF_E_TRANSFORM_NEED_MORE_INPUT (0xC00D6D72)",
                    HResult.describe(HResult.MF_E_TRANSFORM_NEED_MORE_INPUT));
            assertEquals(
                    "MF_E_TRANSFORM_STREAM_CHANGE (0xC00D6D61)",
                    HResult.describe(HResult.MF_E_TRANSFORM_STREAM_CHANGE));
            assertEquals("MF_E_NOTACCEPTING (0xC00D36B5)", HResult.describe(HResult.MF_E_NOTACCEPTING));
            assertEquals("MF_E_BUFFERTOOSMALL (0xC00D36B1)", HResult.describe(0xC00D_36B1));
            assertEquals("MF_E_NO_MORE_TYPES (0xC00D36B9)", HResult.describe(HResult.MF_E_NO_MORE_TYPES));
            assertEquals("MF_E_TRANSFORM_TYPE_NOT_SET (0xC00D6D60)", HResult.describe(0xC00D_6D60));
            assertEquals("RPC_E_CHANGED_MODE (0x80010106)", HResult.describe(HResult.RPC_E_CHANGED_MODE));
            assertEquals("S_FALSE (0x00000001)", HResult.describe(1));
            assertEquals("0x80001234", HResult.describe(0x8000_1234));
            assertNull(HResult.name(0x8000_1234));
        }

        @Test
        @DisplayName("a failure is a negative code; S_FALSE is a success")
        void check() {
            assertTrue(HResult.failed(HResult.E_FAIL));
            assertFalse(HResult.failed(HResult.S_FALSE));
            HResult.check("Something", HResult.S_OK);
            HResult.check("Something", HResult.S_FALSE);
            var failure = assertThrows(HResult.Failure.class, () -> HResult.check("MFStartup", HResult.E_NOTIMPL));
            assertEquals(HResult.E_NOTIMPL, failure.hresult());
            assertEquals("MFStartup failed: E_NOTIMPL (0x80004001)", failure.getMessage());
        }
    }
}
