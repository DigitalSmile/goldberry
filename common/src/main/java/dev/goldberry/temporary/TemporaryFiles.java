package dev.goldberry.temporary;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.SequencedMap;

import org.jspecify.annotations.Nullable;

import dev.goldberry.log.Logs;

/// Files owned by the process because a library can be reopened or an
/// external application can read a drop after the source window closes.
/// Cleanup is best effort. A mapped library can remain locked on Windows.
///
/// [Native libraries](https://goldberry.dev/docs/native.html)
public final class TemporaryFiles {
    private static final SequencedMap<Path, Object> PATHS = new LinkedHashMap<>();
    private static boolean closing;

    private TemporaryFiles() {}

    /// Register newly created local paths, parents before children.
    /// The first registration fixes deletion order. Never pass a user's
    /// file or an installed library. Safe to call from any thread.
    public static synchronized void keepUntilExit(Path... generated) throws IOException {
        if (closing) {
            throw new IllegalStateException("Temporary file cleanup has begun");
        }
        var paths = new LinkedHashMap<Path, Object>();
        for (var path : generated) {
            if (path.getFileSystem() != FileSystems.getDefault()) {
                throw new IllegalArgumentException("Expected a local temporary path");
            }
            paths.put(path, identity(path));
        }
        if (PATHS.isEmpty() && !paths.isEmpty()) {
            var hook = Thread.ofPlatform()
                    .name("goldberry-temporary-files")
                    .inheritInheritableThreadLocals(false)
                    .unstarted(TemporaryFiles::delete);
            hook.setContextClassLoader(null);
            Runtime.getRuntime().addShutdownHook(hook);
        }
        paths.forEach(PATHS::putIfAbsent);
    }

    /// Rolls back a failed creation in reverse order, attaching any cleanup
    /// failures to the original. Use null where creation did not succeed.
    public static void discard(Throwable failure, @Nullable Path... generated) {
        for (int i = generated.length - 1; i >= 0; i--) {
            var path = generated[i];
            if (path == null) {
                continue;
            }
            try {
                Files.deleteIfExists(path);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
        }
    }

    private static Object identity(Path path) throws IOException {
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() && !attributes.isDirectory()) {
            throw new IOException("Expected a temporary file or directory");
        }
        var key = attributes.fileKey();
        if (key != null) {
            return key;
        }
        if (attributes.isDirectory()) {
            return attributes.creationTime();
        }
        // Windows can preserve creation time when a different file takes the same name.
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return new Contents(attributes.creationTime(), HexFormat.of().formatHex(digest.digest()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private record Contents(FileTime created, String digest) {}

    private static synchronized void delete() {
        closing = true;
        for (var entry : PATHS.reversed().entrySet()) {
            var path = entry.getKey();
            try {
                if (entry.getValue().equals(identity(path))) {
                    Files.deleteIfExists(path);
                }
            } catch (NoSuchFileException alreadyRemoved) {
                // The recipient may have moved a dropped file.
            } catch (IOException | RuntimeException failure) {
                Logs.of(TemporaryFiles.class).debug("Could not remove a temporary file on exit", failure);
            }
        }
    }
}
