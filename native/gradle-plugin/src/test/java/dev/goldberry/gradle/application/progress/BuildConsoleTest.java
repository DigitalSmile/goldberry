package dev.goldberry.gradle.application.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.UUID;

import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.configuration.ConsoleOutput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.gradle.application.progress.BuildProgress.Step;

class BuildConsoleTest {
    private static final String TARGET = "linux-x64";
    private static final Clock CLOCK = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

    @Test
    void richReplayMatchesTheLiveTreeAndKeepsFormattingOutOfPlainFiles(@TempDir Path root) throws IOException {
        var log = new BuildLog(root, UUID.randomUUID(), TARGET, rich());
        var output = new ArrayList<String>();
        var file = Files.writeString(root.resolve("counter.deb"), "deb");
        try (var parent = new BuildProgress(log, ":collect", output::add, output::add, CLOCK, Step.COLLECT, null)) {
            try (var child = parent.child(Step.TRANSFER)) {
                child.transfer(1, -1);
                child.transfer(2, 4);
                child.transfer(3, 4);
                child.transfer(4, 4);
                child.downloaded(4);
                child.success();
            }
            parent.artifact(file);
        }
        log.console.artifacts(TARGET, output::add);
        assertTrue(output.stream().anyMatch(line -> line.contains("└─ [   ...    ]")));
        assertTrue(output.stream().anyMatch(line -> line.contains("[█████░░░░░]")));
        assertTrue(output.stream().anyMatch(line -> line.contains("[██████████]")));
        assertTrue(output.stream().anyMatch(line -> line.contains("\u001b[32m✓") && line.endsWith("0 ms")));
        assertFalse(output.toString().contains("3 of 4 bytes"));
        assertEquals("[linux-x64] Output counter.deb (3 bytes)", output.get(output.size() - 1));

        var replay = new ArrayList<String>();
        ReplayBuild.replay(root, log.id, replay::add, BuildConsoleTest::rich);
        assertEquals(output, replay);
        var verbose = new ArrayList<String>();
        ReplayBuild.replay(root, log.id, verbose::add,
                () -> new BuildConsole(ConsoleOutput.Rich, LogLevel.INFO, false, false));
        assertTrue(verbose.stream().anyMatch(line -> line.contains("[#######---]") && line.contains("3 of 4 bytes")));
        assertFalse(verbose.toString().contains("\u001b"));
        for (var path : List.of(log.file, log.file.resolveSibling("events.jsonl"))) {
            var text = Files.readString(path);
            assertTrue(text.contains("3 of 4 bytes"));
            assertFalse(text.contains("\u001b") || text.contains("\\u001b") || text.contains("█"));
        }
    }

    @ParameterizedTest
    @EnumSource(value = ConsoleOutput.class, names = {"Plain", "Auto"})
    void plainAndAutomaticOutputKeepTheMessagesAndEverySample(ConsoleOutput mode) {
        var console = new BuildConsole(mode, LogLevel.LIFECYCLE, true, true);
        var lines = new ArrayList<String>();
        console.event(TARGET, sample(":package", 1, 0), lines::add);
        console.event(TARGET, sample(":package", 2, 1), lines::add);
        assertEquals(List.of("[linux-x64] 1 of 10 files", "[linux-x64] 2 of 10 files"), lines);
    }

    @Test
    void throttlesByTaskAndEventTimeWithoutDroppingTheLastSample() {
        var console = rich();
        var lines = new ArrayList<String>();
        console.event(TARGET, sample(":first", 1, 0), lines::add);
        console.event(TARGET, sample(":first", 2, 100), lines::add);
        console.event(TARGET, sample(":second", 3, 120), lines::add);
        console.event(TARGET, sample(":first", 4, 250), lines::add);
        console.event(TARGET, sample(":first", 10, 251), lines::add);
        assertEquals(4, lines.size());
        assertFalse(lines.toString().contains("2 of 10"));
        assertTrue(lines.get(3).endsWith("10 of 10 files"));
    }

    @ParameterizedTest
    @EnumSource(value = ConsoleOutput.class, names = {"Rich", "Verbose", "Colored"})
    void explicitDecoratedModesHonorAnAsciiOnlyClient(ConsoleOutput mode) {
        var console = new BuildConsole(mode, LogLevel.LIFECYCLE, false, false);
        var lines = new ArrayList<String>();
        console.event(TARGET, sample(":package", 2, 0), lines::add);
        assertEquals(List.of("[linux-x64] [##--------] 2 of 10 files"), lines);
    }

    @Test
    void preservesTheCollectedTargetWhenTheSharedQueueWasCancelled(@TempDir Path root) throws IOException {
        var log = new BuildLog(root, UUID.randomUUID(), TARGET, rich());
        var lines = new ArrayList<String>();
        try (var step = new BuildProgress(log, ":collect", lines::add, lines::add, CLOCK, Step.COLLECT, null)) {
            try (var queue = step.child(Step.QUEUE)) {
                queue.cancelled();
            }
            step.artifact(Files.writeString(root.resolve("counter"), "exe"));
        }
        log.console.artifacts(TARGET, lines::add);
        assertEquals("[linux-x64] Output counter (3 bytes)", lines.get(lines.size() - 1));
        var replay = new ArrayList<String>();
        ReplayBuild.replay(root, log.id, replay::add, BuildConsoleTest::rich);
        assertEquals(lines, replay);
    }

    @Test
    void showsSuccessfulToolExitsOnDemandAndAlwaysExplainsFailures() {
        var lines = new ArrayList<String>();
        var compact = rich();
        var verbose = new BuildConsole(ConsoleOutput.Verbose, LogLevel.INFO, false, true);
        for (int code : List.of(0, 2)) {
            var event = Map.of("message", "[linux-x64] dpkg-deb exited with code " + code,
                    "status", "progress", "exitCode", code);
            compact.event(TARGET, event, lines::add);
            verbose.event(TARGET, event, lines::add);
        }
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).endsWith("code 0"));
        assertTrue(lines.get(1).endsWith("code 2"));
        assertTrue(lines.get(2).endsWith("code 2"));
    }

    @Test
    void suppressesUnverifiedResultsOnFailureAndKeepsTheRemedy(@TempDir Path root) throws IOException {
        var log = new BuildLog(root, UUID.randomUUID(), TARGET, rich());
        var output = new ArrayList<String>();
        var file = Files.writeString(root.resolve("counter.deb"), "deb");
        try (var step = new BuildProgress(log, ":package", output::add, output::add, CLOCK, Step.PACKAGE, null)) {
            step.toolExit("token=secret", 0);
            step.artifact(file);
        }
        try (var step = new BuildProgress(log, ":verify", output::add, output::add, CLOCK, Step.VERIFY, null)) {
            step.outcome("failed", 1250);
        }
        log.console.artifacts(TARGET, output::add);
        var last = output.get(output.size() - 1);
        assertTrue(last.contains("checksum") && last.contains("build.log") && last.endsWith("1.3 s"), last);
        assertFalse(output.toString().contains("secret"));
        assertFalse(Files.readString(log.file.resolveSibling("events.jsonl")).contains("secret"));
    }

    @Test
    void replayFiltersUntrustedTextBeforeAddingDecoration() {
        var console = rich();
        var lines = new ArrayList<String>();
        console.event(TARGET, Map.of("message", "[linux-x64] token=hidden", "status", "success",
                "output", "\u001b[2Jhidden", "artifactBytes", 13), lines::add);
        console.artifacts(TARGET, lines::add);
        assertFalse(lines.toString().contains("hidden"));
        assertFalse(lines.toString().contains("\u001b[2J"));
    }

    private static BuildConsole rich() {
        return new BuildConsole(ConsoleOutput.Rich, LogLevel.LIFECYCLE, true, true);
    }

    private static Map<String, Object> sample(String task, int completed, int elapsed) {
        return Map.of("message", "[linux-x64] " + completed + " of 10 files", "status", "progress",
                "elapsedMillis", elapsed, "task", task, "unit", "files", "completed", completed, "total", 10);
    }
}
