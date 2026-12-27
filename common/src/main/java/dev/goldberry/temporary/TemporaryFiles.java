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
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;

import org.jspecify.annotations.Nullable;

import dev.goldberry.log.Logs;

/// Files owned by the process because a library can be reopened or an
/// external application can read a drop after the source window closes.
/// Cleanup is best effort. A mapped library can remain locked on Windows.
///
/// [Native libraries](https://goldberry.dev/docs/native.html)
public final class TemporaryFiles {
    private static final SequencedMap<Path, Identity> PATHS = new LinkedHashMap<>();
    private static boolean closing;

    private TemporaryFiles() {}

    /// Register newly created local paths, parents before children.
    /// The first registration fixes deletion order. Never pass a user's
    /// file or an installed library. Safe to call from any thread.
    public static void keepUntilExit(Path... generated) throws IOException {
        keepUntilExit(Map.of(), generated);
    }

    /// Register generated files with the SHA-256 digests computed while
    /// writing them. Their parent directories are registered first.
    public static synchronized void keepUntilExit(Map<Path, byte[]> written, Path... generated) throws IOException {
        if (closing) {
            throw new IllegalStateException("Temporary file cleanup has begun");
        }
        var paths = new LinkedHashMap<Path, Identity>();
        for (var path : generated) {
            paths.put(path, identity(path, null));
        }
        for (var file : written.entrySet()) {
            paths.put(file.getKey(), identity(file.getKey(), file.getValue()));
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

    // A file system can reuse a deleted file's key and timestamp together.
    private record Identity(
            FileTime created,
            @Nullable Object key,
            @Nullable String contents) {
        boolean matches(Path path) throws IOException {
            var current = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!created.equals(current.creationTime()) || !Objects.equals(key, current.fileKey())) {
                return false;
            }
            return contents == null ? current.isDirectory() : current.isRegularFile() && contents.equals(digest(path));
        }
    }

    private static Identity identity(Path path, byte @Nullable [] written) throws IOException {
        if (path.getFileSystem() != FileSystems.getDefault()) {
            throw new IllegalArgumentException("Expected a local temporary path");
        }
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isDirectory() && written == null) {
            return new Identity(attributes.creationTime(), attributes.fileKey(), null);
        }
        if (!attributes.isRegularFile()) {
            throw new IOException("Expected a temporary file or directory");
        }
        var contents = written == null ? digest(path) : HexFormat.of().formatHex(written);
        return new Identity(attributes.creationTime(), attributes.fileKey(), contents);
    }

    private static String digest(Path path) throws IOException {
        var digest = sha256();
        try (var in = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /// A fresh digest for a generated file.
    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static synchronized void delete() {
        closing = true;
        for (var entry : PATHS.reversed().entrySet()) {
            var path = entry.getKey();
            try {
                if (entry.getValue().matches(path)) {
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
