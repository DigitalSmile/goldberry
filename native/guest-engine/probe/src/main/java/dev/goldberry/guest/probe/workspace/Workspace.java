package dev.goldberry.guest.probe.workspace;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/// Streams one curated POSIX tree between the coordinator and a disposable guest.
/// Directory records precede their children. An empty name ends the tree.
public final class Workspace {
    private static final int FILE = 0;
    private static final int EXECUTABLE = 1;
    private static final int DIRECTORY = 2;
    private final byte[] buffer = new byte[16384];
    private int entries;
    private long remaining = 512L << 20;

    private Workspace() {}

    /// Send a quiescent input or output directory, excluding Git and Gradle state.
    /// The caller owns the stream and flushes it at the protocol boundary.
    public static void send(Path root, DataOutputStream out) throws IOException {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a workspace directory");
        }
        var tree = new Workspace();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
                if (!dir.equals(root)) {
                    if (excluded(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    out.writeUTF(tree.name(root.relativize(dir)));
                    out.writeByte(DIRECTORY);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (excluded(file)) {
                    return FileVisitResult.CONTINUE;
                }
                var name = tree.name(root.relativize(file));
                if (!attributes.isRegularFile()
                        || (int) Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS) != 1) {
                    throw new IOException("Unsupported workspace link or special file: " + name);
                }
                try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                    out.writeUTF(name);
                    var mode = Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS);
                    out.writeByte(mode.contains(PosixFilePermission.OWNER_EXECUTE) ? EXECUTABLE : FILE);
                    out.writeLong(attributes.size());
                    out.write(tree.copy(attributes.size(), input, out));
                    if (input.read() != -1) {
                        throw new IOException("Workspace file grew during transfer");
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        out.writeUTF("");
    }

    /// Create a private directory under a trusted parent. The caller must discard the
    /// staging directory on failure and publish the result only after successful return.
    public static void receive(Path newRoot, DataInputStream in) throws IOException {
        var tree = new Workspace();
        var owner = PosixFilePermissions.fromString("rwx------");
        Files.createDirectory(newRoot, PosixFilePermissions.asFileAttribute(owner));
        for (var name = in.readUTF(); !name.isEmpty(); name = in.readUTF()) {
            var path = newRoot.resolve(tree.entry(name));
            int kind = in.readUnsignedByte();
            switch (kind) {
                case DIRECTORY -> Files.createDirectory(path);
                case FILE, EXECUTABLE -> {
                    try (var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
                        var digest = tree.copy(in.readLong(), in, output);
                        var expected = new byte[digest.length];
                        in.readFully(expected);
                        if (!MessageDigest.isEqual(digest, expected)) {
                            throw new IOException("Workspace checksum mismatch");
                        }
                    }
                    if (kind == EXECUTABLE) {
                        Files.setPosixFilePermissions(path, owner);
                    }
                }
                default -> throw new IOException("Invalid workspace entry type");
            }
        }
    }

    private static boolean excluded(Path path) {
        var name = path.getFileName().toString();
        return name.equals(".git") || name.equals(".gradle");
    }

    private String name(Path relative) throws IOException {
        var text = relative.toString();
        if (!entry(text).equals(relative)) {
            throw new IOException("Unrepresentable workspace path");
        }
        return text;
    }

    private Path entry(String name) throws IOException {
        if (++entries > 16384 || name.length() > 4096 || name.contains("\\") || name.contains(":")
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new IOException("Invalid workspace entry");
        }
        try {
            var path = Path.of(name);
            if (path.isAbsolute() || !path.toString().equals(name) || path.getNameCount() > 64) {
                throw new IOException("Invalid workspace path");
            }
            for (var component : path) {
                if (component.toString().equals("..") || component.toString().equals(".") || excluded(component)) {
                    throw new IOException("Invalid workspace path component");
                }
            }
            return path;
        } catch (InvalidPathException e) {
            throw new IOException("Invalid workspace path", e);
        }
    }

    private byte[] copy(long size, InputStream in, OutputStream out) throws IOException {
        if (size < 0 || size > remaining) {
            throw new IOException("Invalid workspace size");
        }
        remaining -= size;
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            while (size > 0) {
                int count = in.read(buffer, 0, (int) Math.min(buffer.length, size));
                if (count < 0) {
                    throw new EOFException("Truncated workspace file");
                }
                hash.update(buffer, 0, count);
                out.write(buffer, 0, count);
                size -= count;
            }
            return hash.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
