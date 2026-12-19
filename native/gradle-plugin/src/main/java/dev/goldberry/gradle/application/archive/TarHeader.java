package dev.goldberry.gradle.application.archive;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/// Reads the USTAR subset shared by hosted executables and guest engines.
/// Callers validate the name against their layout before using it as a path.
public record TarHeader(String name, long mode, long size, boolean directory) {
    private static final int BLOCK = 512;
    private static final int CHECKSUM = 148;
    private static final int TYPE = 156;

    /// Returns the next ordinary file or directory header, or null after a complete trailer.
    public static TarHeader read(InputStream source) throws IOException {
        var header = source.readNBytes(BLOCK);
        if (header.length != BLOCK) {
            throw new IOException("Truncated TAR header");
        }
        if (allZero(header)) {
            // Two end blocks plus up to 19 blocks of padding to a 10 KiB record.
            var tail = source.readNBytes(20 * BLOCK + 1);
            if (tail.length < BLOCK || tail.length % BLOCK != 0 || !allZero(tail)) {
                throw new IOException("Invalid TAR end marker");
            }
            return null;
        }
        var checksum = octal(header, CHECKSUM, 8);
        Arrays.fill(header, CHECKSUM, TYPE, (byte) ' ');
        for (var value : header) {
            checksum -= Byte.toUnsignedInt(value);
        }
        var directory = header[TYPE] == '5';
        var mode = octal(header, 100, 8);
        var size = octal(header, 124, 12);
        if (checksum != 0 || !text(header, 257, 6).equals("ustar") || !text(header, 263, 2).equals("00")
                || mode > 0b111_111_111 || (directory ? size != 0 : header[TYPE] != '0' && header[TYPE] != 0)) {
            throw new IOException("Expected an ordinary USTAR file or directory");
        }
        var prefix = text(header, 345, 155);
        var name = text(header, 0, 100);
        return new TarHeader(prefix.isEmpty() ? name : prefix + "/" + name, mode, size, directory);
    }

    /// Verify zero padding after exactly [#size()] payload bytes.
    public void skipPadding(InputStream source) throws IOException {
        int count = (int) ((BLOCK - size % BLOCK) % BLOCK);
        var padding = source.readNBytes(count);
        if (padding.length != count || !allZero(padding)) {
            throw new IOException("Invalid TAR entry padding");
        }
    }

    private static boolean allZero(byte[] bytes) {
        for (var value : bytes) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private static String text(byte[] bytes, int start, int length) throws IOException {
        var end = start;
        while (end < start + length && bytes[end] != 0) {
            end++;
        }
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, end - start)).toString();
    }

    private static long octal(byte[] header, int start, int length) throws IOException {
        try {
            return Long.parseUnsignedLong(text(header, start, length).strip(), 8);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid number in TAR header", e);
        }
    }
}
