package dev.goldberry.gradle.application.archive;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/// Stages native build artifacts on the destination filesystem before making them visible.
public final class ArchiveFiles {
    private static final Pattern UNSAFE_NAME = Pattern.compile("[<>:\"/\\\\|?*\\p{Cntrl}]|[ .]$");
    private static final Pattern DEVICE_NAME = Pattern.compile(
            "(?i)^(?:con|prn|aux|nul|conin\\$|conout\\$|com[1-9¹²³]|lpt[1-9¹²³]) *(?:\\.|$)");

    private ArchiveFiles() {}

    /// Requires one portable filename, excluding path separators and Windows device names.
    public static void checkSegment(String name) throws IOException {
        if (name.isBlank() || !StandardCharsets.UTF_8.newEncoder().canEncode(name)
                || UNSAFE_NAME.matcher(name).find() || DEVICE_NAME.matcher(name).find()) {
            throw new IOException("Invalid filename in native artifact.");
        }
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /// Computes the lowercase SHA-256 digest without buffering the whole artifact.
    public static String sha256(Path file) throws IOException {
        try (var input = new DigestInputStream(Files.newInputStream(file), sha256())) {
            input.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(input.getMessageDigest().digest());
        }
    }

    /// One SHA-256 manifest entry for an artifact beside its checksum file.
    public static String checksum(Path file) throws IOException {
        return sha256(file) + "  " + file.getFileName() + "\n";
    }

    /// Copies a staged tree into a fresh directory, retaining executable permissions and refusing links.
    public static void copyTree(Path source, Path destination) throws IOException {
        try (var paths = Files.walk(source)) {
            for (var path : paths.toList()) {
                var target = destination.resolve(source.relativize(path));
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(target);
                } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.copy(path, target);
                } else {
                    throw new IOException("Cannot package link or special file: " + path);
                }
            }
        }
    }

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
