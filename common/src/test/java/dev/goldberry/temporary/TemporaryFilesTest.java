package dev.goldberry.temporary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TemporaryFilesTest {

    @Test
    void removesOnlyOwnedPathsInReverseOrderAtExit(@TempDir Path root) throws Exception {
        var child = new ProcessBuilder(
                        ProcessHandle.current().info().command().orElseThrow(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        Owner.class.getName(),
                        root.toString())
                .inheritIO()
                .start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "child JVM did not exit");
            assertEquals(0, child.exitValue());
        } finally {
            child.destroyForcibly();
        }
        assertFalse(Files.exists(root.resolve("owned")));
        assertEquals("keep", Files.readString(root.resolve("other/user.txt")));
        assertEquals("replacement", Files.readString(root.resolve("replaced")));
        assertEquals("replacement", Files.readString(root.resolve("recreated")));
        assertEquals("replacement", Files.readString(root.resolve("edited")));
    }

    static final class Owner {
        static void main(String[] args) throws IOException {
            var root = Path.of(args[0]);
            var directory = Files.createDirectory(root.resolve("owned"));
            var file = Files.writeString(directory.resolve("file"), "available");
            TemporaryFiles.keepUntilExit(directory, file);
            TemporaryFiles.keepUntilExit(directory);
            var other = Files.createDirectory(root.resolve("other"));
            Files.writeString(other.resolve("user.txt"), "keep");
            TemporaryFiles.keepUntilExit(other);
            var replaced = Files.writeString(root.resolve("replaced"), "old content");
            TemporaryFiles.keepUntilExit(replaced);
            var next = Files.writeString(root.resolve("new"), "replacement");
            Files.move(next, replaced, StandardCopyOption.REPLACE_EXISTING);
            var recreated = Files.writeString(root.resolve("recreated"), "old content");
            TemporaryFiles.keepUntilExit(recreated);
            Files.delete(recreated);
            Files.writeString(recreated, "replacement");
            var bytes = "old content".getBytes(StandardCharsets.UTF_8);
            var edited = Files.write(root.resolve("edited"), bytes);
            TemporaryFiles.keepUntilExit(Map.of(edited, TemporaryFiles.sha256().digest(bytes)));
            Files.writeString(edited, "replacement");
            if (!Files.readString(file).equals("available")) {
                throw new AssertionError("file lost before exit");
            }
        }
    }

    @Test
    void rollbackContinuesAfterAnUnownedChildBlocksDeletion(@TempDir Path root) throws IOException {
        var first = Files.createFile(root.resolve("created"));
        var occupied = Files.createDirectory(root.resolve("occupied"));
        var keep = Files.writeString(occupied.resolve("user"), "keep");
        var failure = new IOException("copy failed");
        TemporaryFiles.discard(failure, first, occupied, null);
        assertEquals(1, failure.getSuppressed().length);
        assertEquals("keep", Files.readString(keep));
        assertFalse(Files.exists(first));
    }

    @Test
    void refusesPathsInCloseableFileSystems(@TempDir Path root) throws IOException {
        try (var zip = FileSystems.newFileSystem(root.resolve("bundle.zip"), Map.of("create", "true"))) {
            assertThrows(IllegalArgumentException.class, () -> TemporaryFiles.keepUntilExit(zip.getPath("/file")));
        }
    }
}
