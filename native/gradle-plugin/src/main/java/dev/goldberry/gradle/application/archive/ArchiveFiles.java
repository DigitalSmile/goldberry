package dev.goldberry.gradle.application.archive;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

/// Stages native build artifacts on the destination filesystem before making them visible.
public final class ArchiveFiles {
    private ArchiveFiles() {}

    /// Removes one task output tree without following symbolic links.
    public static void removeOutput(Path directory) throws IOException {
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                if (error != null) {
                    throw error;
                }
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /// Copies up to the byte limit to a new file, leaving the source open.
    public static long copyAtMost(InputStream source, Path path, long limit) throws IOException {
        var buffer = new byte[8192];
        long size = 0;
        try (var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            while (size < limit) {
                var count = source.readNBytes(buffer, 0, (int) Math.min(buffer.length, limit - size));
                if (count == 0) {
                    break;
                }
                output.write(buffer, 0, count);
                size += count;
            }
        }
        return size;
    }

    /// Publishes a completed directory in one move and returns the path of its primary file.
    public static Path publish(Path destination, Contents contents) throws IOException {
        var parent = Files.createDirectories(destination.toAbsolutePath().getParent());
        try (var temporary = new Workspace(Files.createTempDirectory(parent, ".goldberry-target-"))) {
            var result = Files.createDirectory(temporary.path().resolve("result"));
            var primary = contents.stage(temporary.path(), result);
            Files.move(result, destination, StandardCopyOption.ATOMIC_MOVE);
            return destination.resolve(primary);
        }
    }

    /// Writes verified files to the result directory, using its parent as scratch space.
    @FunctionalInterface
    public interface Contents {
        /// Returns the relative name of the primary file in the result.
        String stage(Path temporary, Path result) throws IOException;
    }

    private record Workspace(Path path) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            removeOutput(path);
        }
    }
}
