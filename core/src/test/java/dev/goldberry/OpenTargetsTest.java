package dev.goldberry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("what the system asks an application to open")
class OpenTargetsTest {

    @Test
    @DisplayName("a URL is opened as it came, an existing file as a file URI, and anything else not at all")
    void targets(@TempDir Path directory) throws IOException {
        assertEquals(Optional.of(URI.create("tessera://invite/42")), OpenTargets.of("tessera://invite/42"));
        assertEquals(
                Optional.of(URI.create("https://example.org/a?b=c")), OpenTargets.of(" https://example.org/a?b=c "));

        var file = Files.writeString(directory.resolve("notes one.txt"), "x");
        assertEquals(Optional.of(file.toAbsolutePath().toUri()), OpenTargets.of(file.toString()));

        assertEquals(Optional.empty(), OpenTargets.of("--minimised"), "a flag is the application's");
        assertEquals(
                Optional.empty(),
                OpenTargets.of(directory.resolve("missing.txt").toString()));
        assertEquals(Optional.empty(), OpenTargets.of(""));
    }

    @Test
    @DisplayName("a relative file belongs to the launching directory even when the running copy has a namesake")
    void forHandoff(@TempDir Path receiver) throws IOException {
        var local = Files.createTempFile(Path.of(""), "notes ", ".txt");
        var name = local.getFileName().toString();
        try {
            Files.createFile(receiver.resolve(name));
            var link = "tessera://invite/42";
            var arguments = OpenTargets.forHandoff(List.of("--minimised", name, link));
            assertEquals(List.of("--minimised", local.toUri().toString(), link), arguments);
        } finally {
            Files.delete(local);
        }
        assertEquals(List.of(), OpenTargets.forHandoff(List.of(name)), "only the receiver has this file now");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    @DisplayName("a trailing space distinguishes a file from its neighbour")
    void exactPath(@TempDir Path directory) throws IOException {
        Files.createFile(directory.resolve("f"));
        var spaced = Files.createFile(directory.resolve("f "));
        assertEquals(Optional.of(spaced.toUri()), OpenTargets.of(spaced.toString()));
        assertEquals(List.of(spaced.toUri().toString()), OpenTargets.forHandoff(List.of(spaced.toString())));
    }
}
