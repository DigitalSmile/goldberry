package dev.goldberry.media.platform.macos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("macOS framework loading and status")
class SmallPartsTest {

    @Nested
    @DisplayName("OsStatus")
    class OsStatusTest {

        @Test
        @DisplayName("four-character codes go both ways")
        void fourCharacterCodes() {
            assertEquals(0x6161_6320, OsStatus.code("aac "));
            assertEquals("aac ", OsStatus.fourCc(OsStatus.code("aac ")));
            assertNull(OsStatus.fourCc(-12_903));
            assertThrows(IllegalArgumentException.class, () -> OsStatus.code("abc"));
            assertThrows(IllegalArgumentException.class, () -> OsStatus.code("abéc"));
        }

        @Test
        @DisplayName("a status is described by its name, its code, or its number")
        void describe() {
            assertEquals("kVTInvalidSessionErr (-12903)", OsStatus.describe(OsStatus.VT_INVALID_SESSION));
            assertEquals("'fmt?' (" + OsStatus.code("fmt?") + ")", OsStatus.describe(OsStatus.code("fmt?")));
            assertEquals("-1", OsStatus.describe(-1));
        }

        @Test
        @DisplayName("check passes noErr and raises the rest with the status")
        void check() {
            OsStatus.check("f", OsStatus.OK);
            var failure = assertThrows(OsStatus.Failure.class, () -> OsStatus.check("AudioConverterNew", -50));
            assertEquals(-50, failure.status());
            assertTrue(failure.getMessage().startsWith("AudioConverterNew failed: kAudio_ParamError"));
        }
    }

    @Nested
    @DisplayName("Frameworks")
    class FrameworksTest {

        @Test
        @DisplayName("only macOS is macOS")
        void isMac() {
            assertTrue(Frameworks.isMac("Mac OS X"));
            assertTrue(!Frameworks.isMac("Linux"));
            assertTrue(!Frameworks.isMac("Windows 11"));
        }

        @Test
        @DisplayName("elsewhere the frameworks are unavailable, and say why")
        void elsewhere() {
            var state = assertInstanceOf(Frameworks.State.Unavailable.class, Frameworks.load("Linux"));
            assertTrue(state.reason().contains("Linux"), state.reason());
        }

        @Test
        @DisplayName("on a Mac every binding resolves")
        void onMac() {
            PlatformRequirement.enforce();
            assertInstanceOf(Frameworks.State.Loaded.class, Frameworks.load(System.getProperty("os.name")));
        }
    }
}
