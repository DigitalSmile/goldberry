package dev.goldberry.natives.sdl.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.foreign.Arena;
import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;

import dev.goldberry.natives.NativeLibraryRequirement;

class SdlClipboardOfferTest {

    @Test
    void malformedOfferReleasesAlreadyCopiedBytes() {
        NativeLibraryRequirement.enforce();
        var clipboard = SdlClipboard.get();
        var previous = clipboard.liveOffers();
        var formats = new LinkedHashMap<String, byte[]>();
        formats.put("image/png", new byte[] {1, 2, 3});
        formats.put("text/plain", null);
        var arena = Arena.ofShared();

        assertThrows(NullPointerException.class, () -> clipboard.offer(formats, arena));

        assertFalse(arena.scope().isAlive());
        assertEquals(previous, clipboard.liveOffers());
    }
}
