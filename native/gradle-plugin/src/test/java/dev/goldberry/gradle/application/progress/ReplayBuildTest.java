package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.progress.BuildProgress.Step;

class ReplayBuildTest {
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void replaysConcurrentStepsInConsoleOrderByTarget(@TempDir Path root) throws IOException {
        var build = UUID.randomUUID();
        var console = new ArrayList<String>();
        for (var target : List.of("linux-x64", "windows-x64")) {
            var log = new BuildLog(root, build, target);
            IntStream.range(0, 8).parallel().forEach(index -> {
                try (var parent = new BuildProgress(log, ":app" + index + ":nativeCompile", console::add,
                        ignored -> {}, Clock.systemUTC(), Step.COMPILE, null)) {
                    try (var child = parent.child(Step.METADATA)) {
                        child.checkpoint("Preparing metadata " + index);
                        child.success();
                    }
                    parent.executable(512);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
            assertEquals("8 success", log.summary());
        }
        var replay = new ArrayList<String>();
        ReplayBuild.replay(root, build.toString(), replay::add);
        assertEquals(80, replay.size());
        assertEquals(console, replay);
    }

    @Test
    void rejectsWrongBuildMissingEventsAndCorruptionWithoutEchoingInput(@TempDir Path root) throws IOException {
        var log = new BuildLog(root, UUID.randomUUID(), "linux-x64");
        var events = log.file.resolveSibling("events.jsonl");
        var message = """
                {"schemaVersion":1,"buildId":"%s","target":"linux-x64","sequence":1,"message":"token=hidden"}
                """.formatted(log.id);
        Files.writeString(events, message);
        var output = new ArrayList<String>();
        ReplayBuild.replay(root, log.id, output::add);
        assertEquals(List.of("[redacted]"), output);
        assertThrows(IOException.class, () -> ReplayBuild.replay(root, "../escape", output::add));
        for (var bad : List.of(message.replace(log.id, "other"), message.replace("linux-x64", "macos-aarch64"),
                message.replace("\"sequence\":1", "\"sequence\":2"), "not JSON: token=hidden")) {
            Files.writeString(events, bad);
            var failure = assertThrows(IOException.class, () -> ReplayBuild.replay(root, log.id, output::add));
            assertFalse(failure.toString().contains("hidden"));
        }
        assertEquals(1, output.size());
    }
}
