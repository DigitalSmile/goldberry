package dev.goldberry.gradle.application.hosted;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Reads the worker's USTAR payload, which contains one ordinary executable.
final class WorkerTar {
    private static final int RECORD = 512;
    private static final int MODE = 100;
    private static final int SIZE = 124;
    private static final int CHECKSUM = 148;
    private static final int TYPE = 156;
    private static final int MAGIC = 257;
    private static final int PREFIX = 345;

    private static final int PERMISSION_BITS = 0b111_111_111;
    private static final int EXECUTE_BITS = 0b001_001_001;
    private static final int OWNER_READ = 0b100_000_000;

    private WorkerTar() {}

    static void verify(Path archive, String executable, Path output) throws IOException {
        try (var source = new BufferedInputStream(Files.newInputStream(archive))) {
            var header = source.readNBytes(RECORD);
            if (header.length != RECORD || (header[TYPE] != '0' && header[TYPE] != 0)
                    || !text(header, MAGIC, 6).equals("ustar") || !text(header, MAGIC + 6, 2).equals("00")
                    || header[PREFIX] != 0 || !text(header, 0, MODE).equals(executable)
                    || !validChecksum(header)) {
                throw new IOException("Hosted TAR must contain the single executable named in its manifest");
            }
            var size = octal(header, SIZE, 12);
            var mode = octal(header, MODE, 8);
            var padding = (RECORD - size % RECORD) % RECORD;
            var end = Files.size(archive) - RECORD - size;
            // Python tarfile rounds up to 20 blocks after writing the two mandatory end blocks.
            var extra = end - padding - 2L * RECORD;
            if (size <= 0 || size > HostedArtifacts.MAX_EXECUTABLE_BYTES
                    || mode > PERMISSION_BITS || (mode & EXECUTE_BITS) == 0
                    || extra < 0 || extra > 19L * RECORD || extra % RECORD != 0) {
                throw new IOException("Hosted TAR has an invalid executable size, mode or end marker");
            }
            if (output == null) {
                source.skipNBytes(size);
            } else if (ArchiveFiles.copyAtMost(source, output, size) != size) {
                throw new IOException("Truncated executable in hosted TAR");
            }
            var trailer = source.readNBytes((int) end);
            if (trailer.length != end || !allZero(trailer) || source.read() != -1) {
                throw new IOException("Hosted TAR contains unexpected data after the executable");
            }
            if (output != null) {
                var flags = EnumSet.noneOf(PosixFilePermission.class);
                for (var permission : PosixFilePermission.values()) {
                    if ((mode & (OWNER_READ >> permission.ordinal())) != 0) {
                        flags.add(permission);
                    }
                }
                Files.setPosixFilePermissions(output, flags);
            }
        }
    }

    private static boolean validChecksum(byte[] header) throws IOException {
        long sum = 8 * ' ';
        for (var index = 0; index < header.length; index++) {
            if (index < CHECKSUM || index >= TYPE) {
                sum += Byte.toUnsignedInt(header[index]);
            }
        }
        return sum == octal(header, CHECKSUM, 8);
    }

    private static boolean allZero(byte[] bytes) {
        for (var value : bytes) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private static String text(byte[] bytes, int start, int length) {
        var end = start;
        while (end < start + length && bytes[end] != 0) {
            end++;
        }
        return new String(bytes, start, end - start, StandardCharsets.UTF_8);
    }

    private static long octal(byte[] header, int start, int length) throws IOException {
        try {
            return Long.parseUnsignedLong(text(header, start, length).strip(), 8);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid number in hosted TAR header", e);
        }
    }
}
