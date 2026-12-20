package dev.goldberry.prototype;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/// Exercises direct and delayed imports and two adjacent Windows x64 runtime functions.
final class WindowsImageTest {
    private static final int PE = 0x80;
    private static final int OPTIONAL = PE + 24;
    private static final int DIRECTORIES = OPTIONAL + 112;
    private static final int TEXT = OPTIONAL + 240;

    public static void main(String[] args) throws IOException {
        var expected = new WindowsImage.Report(0x1000, List.of("KERNEL32.dll"), List.of("advapi32.DLL"), 2);
        var actual = WindowsImage.inspect(image().array());
        if (!expected.equals(actual)) throw new AssertionError(actual);
        var direct = image().putLong(DIRECTORIES + 13 * 8, 0).putInt(0x400, 0);
        if (!WindowsImage.inspect(direct.array()).delayImports().isEmpty()) throw new AssertionError();
        reject(ByteBuffer.allocate(63), "DOS");
        reject(image().putInt(60, Integer.MAX_VALUE), "AMD64");
        reject(image().putChar(PE + 4, (char) 0xaa64), "AMD64");
        reject(image().putChar(PE + 22, (char) 0x2002), "AMD64");
        reject(image().putChar(OPTIONAL, (char) 0x10b), "console");
        reject(image().putChar(OPTIONAL + 68, (char) 2), "console");
        reject(image().putInt(OPTIONAL + 108, 13), "headers");
        reject(image().putInt(TEXT + 20, Integer.MAX_VALUE), "section");
        reject(image().putInt(OPTIONAL + 16, 0x2000), "executable");
        reject(image().putInt(TEXT + 36, 0), "executable");
        reject(image().putInt(DIRECTORIES + 12, 20), "Unterminated import directory");
        reject(image().putInt(0x40c, 0x21ff).put(0x5ff, (byte) 'a'), "Unterminated import name");
        reject(image().put(0x483, (byte) '/'), "DLL name");
        reject(image().putInt(0x410, 0x21f8), "RVA");
        reject(image().putLong(0x4a0, 0x3000), "RVA");
        reject(image().put(0x4c2, (byte) 0), "Empty import name");
        reject(image().putInt(0x440, 0), "RVA-based");
        reject(image().putInt(0x444, 0x2200), "RVA");
        reject(image().putInt(0x448, 0x21fc), "handle");
        reject(image().putInt(0x454, 0x21f8), "RVA");
        reject(image().putLong(0x4d8, 1), "address table");
        reject(image().putLong(0x4b0, Long.MIN_VALUE | 65536), "ordinal");
        reject(image().putInt(DIRECTORIES + 28, 23), "exception");
        reject(image().putInt(0x50c, 0x1008), "runtime function");
        reject(image().putInt(0x510, 0x1201), "executable");
        reject(image().putInt(0x514, 0x2200), "RVA");
        reject(image().put(0x540, (byte) 0), "unwind");
    }

    private static ByteBuffer image() {
        var file = ByteBuffer.allocate(0x600).order(ByteOrder.LITTLE_ENDIAN);
        file.putChar(0, (char) 0x5a4d).putInt(60, PE).putInt(PE, 0x4550);
        file.putChar(PE + 4, (char) 0x8664).putChar(PE + 6, (char) 2);
        file.putChar(PE + 20, (char) 240).putChar(PE + 22, (char) 2);
        file.putChar(OPTIONAL, (char) 0x20b).putInt(OPTIONAL + 16, 0x1000);
        file.putInt(OPTIONAL + 56, 0x3000).putInt(OPTIONAL + 60, 0x200);
        file.putChar(OPTIONAL + 68, (char) 3).putInt(OPTIONAL + 108, 16);
        for (int i = 1; i <= 2; i++) {
            int section = TEXT + (i - 1) * 40;
            file.putInt(section + 8, 0x200).putInt(section + 12, i * 0x1000);
            file.putInt(section + 16, 0x200).putInt(section + 20, i * 0x200);
        }
        file.putInt(TEXT + 36, 0x60000020);
        file.putInt(DIRECTORIES + 8, 0x2000).putInt(DIRECTORIES + 12, 40);
        file.putInt(DIRECTORIES + 104, 0x2040).putInt(DIRECTORIES + 108, 64);
        file.putInt(0x400, 0x20a0).putInt(0x40c, 0x2080).putInt(0x410, 0x20a0);
        file.putInt(0x440, 1).putInt(0x444, 0x2090).putInt(0x448, 0x20f0);
        file.putInt(0x44c, 0x20d0).putInt(0x450, 0x20b0);
        file.put(0x480, "KERNEL32.dll".getBytes(StandardCharsets.US_ASCII));
        file.put(0x490, "advapi32.DLL".getBytes(StandardCharsets.US_ASCII));
        file.putLong(0x4a0, 0x20c0).put(0x4c2, "Sleep".getBytes(StandardCharsets.US_ASCII));
        file.putLong(0x4b0, Long.MIN_VALUE | 7).putLong(0x4d0, 0x1000);
        file.putInt(DIRECTORIES + 24, 0x2100).putInt(DIRECTORIES + 28, 24);
        file.putInt(0x500, 0x1000).putInt(0x504, 0x1010).putInt(0x508, 0x2140);
        file.putInt(0x50c, 0x1010).putInt(0x510, 0x1020).putInt(0x514, 0x2140);
        return file.put(0x540, (byte) 1);
    }

    private static void reject(ByteBuffer image, String reason) throws IOException {
        try {
            WindowsImage.inspect(image.array());
            throw new AssertionError("Accepted invalid " + reason);
        } catch (IOException problem) {
            if (!problem.getMessage().contains(reason)) throw problem;
        }
    }
}
