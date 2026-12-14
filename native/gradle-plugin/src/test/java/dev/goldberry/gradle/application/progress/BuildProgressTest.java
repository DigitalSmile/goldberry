package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import groovy.json.JsonSlurper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildProgressTest {
    private static final Clock CLOCK = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private static final String TASK = ":app:goldberryResolveNativeLibraries";

    @Test
    void replaysTheSameStepsAsThePlainLogs(@TempDir Path root) throws IOException {
        var lines = new ArrayList<String>();
        var step = new BuildProgress(root, "linux-x64", TASK, lines::add, CLOCK, BuildProgress.Step.RESOLVE);
        try (step) {
            step.progress(0, -1);
            step.progress(2, 2);
            step.success();
            assertThrows(IllegalStateException.class, step::success);
        }

        var events = events(step);
        assertEquals(List.of("started", "progress", "progress", "success"),
                events.stream().map(event -> event.get("status")).toList());
        assertEquals(lines, events.stream().map(event -> event.get("message")).toList());
        assertEquals(lines.stream().map(line -> Instant.EPOCH + " " + line).toList(),
                Files.readAllLines(step.logFile()));
        assertNull(events.get(1).get("total"));
        assertEquals(2, events.get(2).get("completed"));
        assertEquals(2, events.get(2).get("total"));
        for (int i = 0; i < events.size(); i++) {
            var event = events.get(i);
            assertEquals(1, event.get("schemaVersion"));
            assertEquals(root.resolve((String) event.get("buildId")).resolve("linux-x64/build.log"), step.logFile());
            assertEquals(TASK, event.get("task"));
            assertEquals("resolve-native-libraries", event.get("stepId"));
            assertNull(event.get("parentId"));
            assertEquals(i + 1, event.get("sequence"));
            assertEquals(Instant.EPOCH.toString(), event.get("timestamp"));
            assertEquals(0, event.get("elapsedMillis"));
        }
    }

    @Test
    void reportsExecutableSizeOnlyAfterLinking(@TempDir Path root) throws IOException {
        var lines = new ArrayList<String>();
        var step = new BuildProgress(root, "linux-x64", ":nativeCompile", lines::add, CLOCK, BuildProgress.Step.COMPILE);
        try (step) {
            step.executable(512);
        }
        var events = events(step);
        assertEquals("native-compile", events.get(0).get("stepId"));
        assertFalse(events.get(0).containsKey("executableBytes"));
        assertEquals("success", events.get(1).get("status"));
        assertEquals(512, events.get(1).get("executableBytes"));
        var failed = new BuildProgress(root, "linux-x64", ":nativeCompile", lines::add, CLOCK, BuildProgress.Step.COMPILE);
        failed.close();
        var terminal = events(failed).get(1);
        assertEquals("failed", terminal.get("status"));
        assertFalse(terminal.containsKey("executableBytes"));
        assertTrue(terminal.get("message").toString().contains("linker"));
    }

    @Test
    void namesOnlyBuildRelativeOutputs(@TempDir Path root) throws IOException {
        var file = Files.writeString(Files.createDirectories(root.resolve("native/packages")).resolve("counter.deb"), "deb");
        var step = new BuildProgress(root.resolve("goldberry/logs"), "linux-x64", ":nativeVerify",
                ignored -> {}, CLOCK, BuildProgress.Step.VERIFY);
        try (step) {
            step.artifact(file);
        }
        var terminal = events(step).get(1);
        assertEquals("counter.deb", terminal.get("artifact"));
        assertEquals("native/packages/counter.deb", terminal.get("output"));
        assertFalse(terminal.toString().contains(root.toString()));
    }

    @Test
    void preservesFailedAttemptsWithoutEchoingSecrets(@TempDir Path root) throws IOException {
        var lines = new ArrayList<String>();
        var unsafe = "https://test.invalid/?token=secret\n\u001b[31m";
        var first = new BuildProgress(root, "windows-x64", unsafe, lines::add, CLOCK, BuildProgress.Step.RESOLVE);
        try (first) {
            assertThrows(IllegalArgumentException.class, () -> first.progress(2, 1));
        }
        try (var retry = new BuildProgress(root, "windows-x64", TASK, lines::add, CLOCK, BuildProgress.Step.RESOLVE)) {
            assertNotEquals(first.logFile(), retry.logFile());
            retry.success();
        }
        var events = events(first);
        assertEquals(List.of("started", "failed"), events.stream().map(event -> event.get("status")).toList());
        assertEquals("ERROR", events.get(1).get("level"));
        assertTrue(lines.get(1).contains("SHA-256"));
        assertTrue(lines.get(1).contains("windows-x64/build.log"));
        var output = lines + Files.readString(first.logFile()) + events;
        assertFalse(output.contains("secret"));
        assertFalse(output.contains("\u001b"));
        assertThrows(IllegalArgumentException.class,
                () -> new BuildProgress(root, "../escape", TASK, lines::add, CLOCK, BuildProgress.Step.RESOLVE));
    }

    private static List<Map<?, ?>> events(BuildProgress progress) throws IOException {
        return Files.readAllLines(progress.logFile().resolveSibling("events.jsonl")).stream()
                .<Map<?, ?>>map(line -> (Map<?, ?>) new JsonSlurper().parseText(line)).toList();
    }
}
