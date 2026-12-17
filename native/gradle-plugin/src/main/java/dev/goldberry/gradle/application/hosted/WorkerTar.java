package dev.goldberry.gradle.application.hosted;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.archive.TarHeader;

/// Reads the worker's USTAR payload, which contains one ordinary executable.
final class WorkerTar {
    private static final int EXECUTE_BITS = 0b001_001_001;
    private static final int OWNER_READ = 0b100_000_000;

    private WorkerTar() {}

    static void verify(Path archive, String executable, Path output) throws IOException {
        try (var source = new BufferedInputStream(Files.newInputStream(archive))) {
            var header = TarHeader.read(source);
            if (header == null || header.directory() || !header.name().equals(executable)) {
                throw new IOException("Hosted TAR must contain the single executable named in its manifest");
            }
            var size = header.size();
            var mode = header.mode();
            if (size <= 0 || size > HostedArtifacts.MAX_EXECUTABLE_BYTES || (mode & EXECUTE_BITS) == 0) {
                throw new IOException("Hosted TAR has an invalid executable size or mode");
            }
            if (output == null) {
                source.skipNBytes(size);
            } else if (ArchiveFiles.copyAtMost(source, output, size) != size) {
                throw new IOException("Truncated executable in hosted TAR");
            }
            header.skipPadding(source);
            if (TarHeader.read(source) != null) {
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
}
