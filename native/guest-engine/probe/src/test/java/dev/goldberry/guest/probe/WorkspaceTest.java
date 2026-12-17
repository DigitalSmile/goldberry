package dev.goldberry.guest.probe;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import dev.goldberry.guest.probe.workspace.Workspace;

/// Checks both directions of the workspace and artifact stream without booting a guest.
final class WorkspaceTest {
    private WorkspaceTest() {}

    public static void run() throws IOException {
        var scratch = Files.createTempDirectory("workspace");
        try {
            roundTrip(scratch);
            rejectLinks(scratch);
            rejectFrames(scratch);
        } finally {
            try (var paths = Files.walk(scratch)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void roundTrip(Path scratch) throws IOException {
        var source = Files.createDirectory(scratch.resolve("source"));
        var script = Files.writeString(source.resolve("gradlew"), "#!/bin/sh\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        var dir = Files.createDirectories(source.resolve("app/src/build"));
        Files.createDirectory(dir.resolve("empty"));
        var text = Files.writeString(dir.resolve("café.kdl"), "☕".repeat(8192));
        Files.createFile(source.resolve(".git"));
        Files.createFile(Files.createDirectory(dir.resolve(".gradle")).resolve("private"));
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        Workspace.send(source, out);
        out.writeInt(42);
        var target = scratch.resolve("copy");
        var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        Workspace.receive(target, in);
        var copy = target.resolve(source.relativize(text));
        var execute = PosixFilePermission.OWNER_EXECUTE;
        if (Files.mismatch(copy, text) != -1 || Files.getPosixFilePermissions(copy).contains(execute)
                || !Files.getPosixFilePermissions(target.resolve("gradlew")).contains(execute)
                || !Files.isDirectory(copy.resolveSibling("empty"))
                || Files.exists(target.resolve(".git")) || Files.exists(copy.resolveSibling(".gradle"))
                || in.readInt() != 42) {
            throw new AssertionError("Workspace contents, permissions or end marker lost");
        }
        reject(target, new byte[2]);
        if (Files.mismatch(copy, text) != -1) {
            throw new AssertionError("Overwrote an existing workspace");
        }
    }

    private static void rejectLinks(Path scratch) throws IOException {
        var external = Files.createFile(scratch.resolve("external"));
        for (var root : List.of("symbolic", "hard")) {
            var source = Files.createDirectory(scratch.resolve(root));
            var link = source.resolve("link");
            if (root.equals("symbolic")) {
                Files.createSymbolicLink(link, external);
            } else {
                Files.createLink(link, external);
            }
            try {
                Workspace.send(source, new DataOutputStream(new ByteArrayOutputStream()));
                throw new AssertionError("Transferred " + root + " link");
            } catch (IOException expected) {
                if (!expected.getMessage().contains("link")) {
                    throw expected;
                }
            }
        }
    }

    private static void rejectFrames(Path scratch) throws IOException {
        int id = 0;
        var escaped = scratch.resolve("escaped");
        for (var name : List.of("../escaped", escaped.toString(), "a/../b", "a//b", "a\\b", "C:/b", "./b",
                ".git", ".gradle", "bad\nname", "a/".repeat(64) + "b")) {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeUTF("a");
            out.writeByte(2);
            out.writeUTF(name);
            out.writeByte(2);
            out.writeUTF("");
            reject(scratch.resolve("bad" + ++id), bytes.toByteArray());
        }
        if (Files.exists(escaped)) {
            throw new AssertionError("Wrote outside the workspace");
        }
        var source = Files.createDirectory(scratch.resolve("single"));
        Files.createFile(source.resolve("file"));
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        Workspace.send(source, out);
        var data = bytes.toByteArray();
        int end = data.length - 2; // Empty UTF end marker.
        bytes.reset();
        out.write(data, 0, end);
        out.write(data);
        reject(scratch.resolve("duplicate"), bytes.toByteArray());
        reject(scratch.resolve("short"), Arrays.copyOf(data, end - 1));
        data[end - 1] ^= 1;
        reject(scratch.resolve("checksum"), data);
        for (long size : new long[]{-1, (512L << 20) + 1}) {
            bytes.reset();
            out.writeUTF("file");
            out.writeByte(0);
            out.writeLong(size);
            var error = reject(scratch.resolve("size" + size), bytes.toByteArray());
            if (!"Invalid workspace size".equals(error.getMessage())) {
                throw error;
            }
        }
    }

    private static IOException reject(Path target, byte[] bytes) {
        try {
            Workspace.receive(target, new DataInputStream(new ByteArrayInputStream(bytes)));
            throw new AssertionError("Accepted invalid workspace " + target);
        } catch (IOException expected) {
            return expected;
        }
    }
}
