package dev.goldberry.gradle.application.archive;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/// One USTAR member and the two mandatory end blocks.
public final class TestTar {
    private TestTar() {}

    public static byte[] archive(String name, int mode, char type, byte[] binary) {
        var bytes = new byte[(3 + (binary.length + 511) / 512) * 512];
        if (name.length() > 100) {
            int split = name.lastIndexOf('/');
            put(bytes, 345, name.substring(0, split));
            name = name.substring(split + 1);
        }
        put(bytes, 0, name);
        put(bytes, 100, String.format(Locale.ROOT, "%07o", mode));
        put(bytes, 124, String.format(Locale.ROOT, "%011o", binary.length));
        bytes[156] = (byte) type;
        put(bytes, 257, "ustar\0" + "00");
        Arrays.fill(bytes, 148, 156, (byte) ' ');
        var checksum = 0;
        for (var index = 0; index < 512; index++) {
            checksum += Byte.toUnsignedInt(bytes[index]);
        }
        put(bytes, 148, String.format(Locale.ROOT, "%06o\0 ", checksum));
        System.arraycopy(binary, 0, bytes, 512, binary.length);
        return bytes;
    }

    private static void put(byte[] archive, int offset, String contents) {
        var text = contents.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(text, 0, archive, offset, text.length);
    }
}
