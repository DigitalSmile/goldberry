package dev.goldberry.gradle.application.guest.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ElfFileTest {
    private static final int BASE = 0x400000;
    private static final int DYNAMIC = 256;
    private static final int STRINGS = 512;

    @TempDir
    Path root;

    // Sectionless ELF64 with a nonzero PT_LOAD base, so virtual addresses differ from file offsets.
    static byte[] library(String needed, String soname, String rpath, String runpath) {
        var file = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
        file.putInt(0x464c457f).put((byte) 2).put((byte) 1).put((byte) 1);
        file.position(16).putShort((short) 3).putShort((short) 62).putInt(1);
        file.putLong(32, 64);
        file.position(52).putShort((short) 64).putShort((short) 56).putShort((short) 2);
        file.putInt(64, 1).putLong(80, BASE).putLong(96, file.capacity()).putLong(104, file.capacity());
        file.putInt(120, 2).putLong(128, DYNAMIC).putLong(136, BASE + DYNAMIC).putLong(152, 160).putLong(160, 160);
        file.position(DYNAMIC).putLong(5).putLong(BASE + STRINGS).putLong(10).putLong(file.capacity() - STRINGS);
        var strings = file.duplicate().position(STRINGS + 1);
        var tags = new int[] {1, 14, 15, 29};
        var values = new String[] {needed, soname, rpath, runpath};
        for (int i = 0; i < tags.length; i++) {
            if (values[i] != null) {
                file.putLong(tags[i]).putLong(strings.position() - STRINGS);
                strings.put(values[i].getBytes(StandardCharsets.UTF_8)).put((byte) 0);
            }
        }
        return file.array();
    }

    private ElfFile parse(byte[] bytes) throws IOException {
        return ElfFile.read(Files.write(root.resolve("library.so"), bytes));
    }

    @Test
    void readsLoaderPathsWithoutDroppingEmptySegments() throws IOException {
        var bytes = library("support.so", "codec.so.1", "$ORIGIN:/usr/lib", ":$ORIGIN/lib:");
        var file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        file.position(DYNAMIC + 96).putLong(1).putLong(128);
        file.position(STRINGS + 128).put("base.so\0".getBytes(StandardCharsets.UTF_8));
        assertEquals(new ElfFile(62, 3, List.of("support.so", "base.so"), "codec.so.1", List.of("$ORIGIN", "/usr/lib"),
                List.of("", "$ORIGIN/lib", ""), List.of(), null, false), parse(bytes));
        file.putLong(152, 112);
        assertThrows(IOException.class, () -> parse(bytes));
    }

    static ByteBuffer executable(String interpreter, String version) {
        var file = ByteBuffer.wrap(library("libc.so.6", null, null, null)).order(ByteOrder.LITTLE_ENDIAN);
        file.putShort(56, (short) 3);
        var bytes = interpreter.getBytes(StandardCharsets.UTF_8);
        file.putInt(176, 3).putLong(184, 768).putLong(208, bytes.length + 1);
        file.position(768).put(bytes);
        file.position(DYNAMIC + 48).putLong(0x6ffffffb).putLong(0x08000000)
                .putLong(0x6ffffffe).putLong(BASE + 448).putLong(0x6fffffff).putLong(1);
        file.position(448).putShort((short) 1).putShort((short) 2).putInt(1).putInt(16).putInt(0);
        file.putInt(472, 32).putInt(476, 16).putInt(488, 48);
        file.position(STRINGS + 32).put(version.getBytes(StandardCharsets.UTF_8));
        file.position(STRINGS + 48).put("GLIBC_2.2.5\0".getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void readsInterpreterPieFlagAndVersionLinks() throws IOException {
        var file = executable("/lib/ld", "GLIBC_2.34");
        assertEquals(new ElfFile(62, 3, List.of("libc.so.6"), null, List.of(), List.of(),
                List.of("GLIBC_2.34", "GLIBC_2.2.5"), "/lib/ld", true), parse(file.array()));
        file.putInt(476, 0);
        assertThrows(IOException.class, () -> parse(file.array()));
        file.putInt(476, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> parse(file.array()));
    }

    @Test
    void rejectsDisablingDefaultLibraryLookup() throws IOException {
        var file = executable("/lib/ld", "GLIBC_2.34");
        file.putLong(DYNAMIC + 56, 0x800);
        assertThrows(IOException.class, () -> parse(file.array()));
    }

    @Test
    void distinguishesDataFromTruncatedOrUnsupportedElf() throws IOException {
        assertNull(parse(new byte[2]));
        assertNull(parse("data".getBytes(StandardCharsets.UTF_8)));
        var bytes = library(null, null, null, null);
        for (int length : List.of(4, 63, 64, DYNAMIC, bytes.length - 1)) {
            assertThrows(IOException.class, () -> parse(Arrays.copyOf(bytes, length)));
        }
        bytes[4] = 1;
        assertThrows(IOException.class, () -> parse(bytes));
        bytes[4] = 2;
        bytes[5] = 2;
        assertThrows(IOException.class, () -> parse(bytes));
    }

    @Test
    void rejectsUnsafeRangesAndStrings() {
        for (int field : List.of(32, 72, 96, 128, 136, 152, DYNAMIC + 8, DYNAMIC + 24, DYNAMIC + 40)) {
            var bytes = library("codec", null, null, null);
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(field, Long.MAX_VALUE);
            assertThrows(IOException.class, () -> parse(bytes), "Offset " + field);
        }
        var bytes = library("codec", null, null, null);
        Arrays.fill(bytes, STRINGS + 1, bytes.length, (byte) 'x');
        assertThrows(IOException.class, () -> parse(bytes));
        assertThrows(IOException.class, () -> parse(library("codec\nfoo", null, null, null)));
        assertThrows(IOException.class, () -> parse(library(null, null, null, "path\t")));
    }
}
