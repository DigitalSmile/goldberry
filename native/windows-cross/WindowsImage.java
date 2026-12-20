package dev.goldberry.prototype;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// Checks a linked Windows x64 console executable without loading it or its DLLs.
final class WindowsImage {
    record Report(int entryRva, List<String> imports, List<String> delayImports, int runtimeFunctions) {}

    private record Section(int start, int virtualSize, int length, int offset, boolean executable) {}

    private final ByteBuffer file;
    private final List<Section> sections = new ArrayList<>();
    private final int optional;

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected the path to a Windows executable");
        var report = inspect(Files.readAllBytes(Path.of(args[0])));
        System.out.printf("AMD64 PE32+ console, entry RVA 0x%x, %d runtime functions%nImports %s%nDelay imports %s%n",
                report.entryRva, report.runtimeFunctions, report.imports, report.delayImports);
    }

    static Report inspect(byte[] bytes) throws IOException {
        var image = new WindowsImage(bytes);
        int entry = image.file.getInt(image.optional + 16);
        image.at(entry, 1, true);
        return new Report(entry, image.imports(false), image.imports(true), image.runtimeFunctions());
    }

    private WindowsImage(byte[] bytes) throws IOException {
        file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        require(bytes.length >= 64 && file.getChar(0) == 0x5a4d, "Missing DOS header");
        int pe = file.getInt(60);
        require(pe >= 64 && pe <= bytes.length - 24 && file.getInt(pe) == 0x4550
                && file.getChar(pe + 4) == 0x8664 && (file.getChar(pe + 22) & 0x2002) == 2,
                "Expected an AMD64 PE executable");
        int count = file.getChar(pe + 6);
        int size = file.getChar(pe + 20);
        optional = pe + 24;
        require(count > 0 && count <= 96 && size >= 224 && size + count * 40 <= bytes.length - optional
                && file.getChar(optional) == 0x20b && file.getChar(optional + 68) == 3,
                "Expected a PE32+ console image");
        int directories = file.getInt(optional + 108);
        int headers = file.getInt(optional + 60);
        int previous = headers;
        require(directories >= 14 && directories <= (size - 112) / 8
                && headers >= optional + size + count * 40 && headers <= bytes.length, "Invalid PE headers");
        for (int i = 0; i < count; i++) {
            int section = optional + size + i * 40;
            int length = file.getInt(section + 8);
            int start = file.getInt(section + 12);
            int raw = file.getInt(section + 16);
            int offset = file.getInt(section + 20);
            require(start >= previous && length >= 0 && (long) start + length <= file.getInt(optional + 56)
                    && raw >= 0 && (raw == 0 || offset >= headers && raw <= bytes.length - offset),
                    "Invalid PE section");
            sections.add(new Section(start, length, Math.min(length, raw), offset,
                    (file.getInt(section + 36) & 0x20000000) != 0));
            previous = start + length;
        }
    }

    // Restrict each read to the part of a loaded section that has bytes in the file.
    private ByteBuffer at(int rva, int length, boolean code) throws IOException {
        for (var section : sections) {
            if (rva < section.start) break;
            int delta = rva - section.start;
            if (length > 0 && length <= section.length - delta && (!code || section.executable)) {
                return file.slice(section.offset + delta, section.length - delta).order(ByteOrder.LITTLE_ENDIAN);
            }
        }
        throw new IOException("Invalid " + (code ? "executable " : "") + "RVA 0x" + Integer.toHexString(rva));
    }

    private ByteBuffer directory(int number) throws IOException {
        int at = optional + 112 + 8 * number;
        int rva = file.getInt(at);
        int length = file.getInt(at + 4);
        if (number == 13 && rva == 0 && length == 0) return ByteBuffer.allocate(0);
        return at(rva, length, false).limit(length);
    }

    private List<String> imports(boolean delay) throws IOException {
        var table = directory(delay ? 13 : 1);
        if (!table.hasRemaining()) return List.of();
        int stride = delay ? 32 : 20;
        var names = new ArrayList<String>();
        for (int pos = 0; pos <= table.limit() - stride; pos += stride) {
            int fields = 0;
            for (int i = 0; i < stride; i += 4) fields |= table.getInt(pos + i);
            if (fields == 0) {
                require(!names.isEmpty(), "Empty import directory");
                return List.copyOf(names);
            }
            require(!delay || table.getInt(pos) == 1, "Expected RVA-based delay imports");
            var name = at(table.getInt(pos + (delay ? 4 : 12)), 1, false);
            int end = terminator(name, 0, 256);
            var dll = new String(name.array(), name.arrayOffset(), end, StandardCharsets.US_ASCII);
            require(dll.matches("(?i)[a-z0-9_-][a-z0-9_.-]*\\.dll"), "Invalid DLL name");
            names.add(dll);
            int lookup = table.getInt(pos + (delay ? 16 : 0));
            int address = table.getInt(pos + (delay ? 12 : 16));
            int length = thunkBytes(lookup == 0 && !delay ? address : lookup);
            require(at(address, length, false).getLong(length - 8) == 0, "Unterminated import address table");
            if (delay) {
                // The loader may place a module handle in zero-filled data with no file bytes.
                int handle = table.getInt(pos + 8);
                require(sections.stream().anyMatch(s -> handle >= s.start && handle - s.start <= s.virtualSize - 8),
                        "Invalid delay import handle");
                for (int field : List.of(20, 24)) {
                    int auxiliary = table.getInt(pos + field);
                    if (auxiliary != 0) at(auxiliary, length, false);
                }
            }
        }
        throw new IOException("Unterminated import directory");
    }

    private int thunkBytes(int lookup) throws IOException {
        var thunks = at(lookup, 8, false);
        while (thunks.remaining() >= 8) {
            long value = thunks.getLong();
            if (value == 0) {
                require(thunks.position() > 8, "Missing import thunks");
                return thunks.position();
            }
            if (value < 0) {
                require((value & Long.MAX_VALUE) <= 0xffff, "Invalid import ordinal");
            } else {
                require(value <= Integer.MAX_VALUE, "Invalid import name RVA");
                var symbol = at((int) value, 3, false);
                require(terminator(symbol, 2, symbol.limit()) > 2, "Empty import name");
            }
        }
        throw new IOException("Unterminated import table");
    }

    private static int terminator(ByteBuffer bytes, int start, int limit) throws IOException {
        for (int i = start; i < Math.min(bytes.limit(), limit); i++) {
            if (bytes.get(i) == 0) return i;
        }
        throw new IOException("Unterminated import name");
    }

    private int runtimeFunctions() throws IOException {
        var table = directory(3);
        require(table.limit() % 12 == 0, "Invalid exception directory");
        int previous = 0;
        while (table.hasRemaining()) {
            int start = table.getInt();
            int end = table.getInt();
            int unwind = table.getInt();
            require(start >= previous && end > start && (unwind & 3) == 0, "Invalid runtime function");
            at(start, end - start, true);
            var info = at(unwind, 4, false);
            int version = info.get(0) & 7;
            int flags = Byte.toUnsignedInt(info.get(0)) >> 3;
            int codes = Byte.toUnsignedInt(info.get(2));
            int extra = flags == 4 ? 12 : flags == 0 ? 0 : 4;
            require((version == 1 || version == 2) && flags <= 4
                    && 4 + 2 * (codes + (codes & 1)) + extra <= info.limit(), "Invalid unwind info");
            previous = end;
        }
        return table.limit() / 12;
    }

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }
}
