package dev.goldberry.gradle.application.nativeimage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.BuildCancelledException;
import org.gradle.api.GradleException;
import org.gradle.api.logging.Logging;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.gradle.application.progress.BuildProgress;

class NativeImageOutputTest {
    @Test
    void distinguishesCancellationFromCompilerFailure(@TempDir Path logs) throws IOException {
        for (var status : List.of(130, 143, 0xc000013a, 137)) {
            var step = new BuildProgress(logs, "linux-x64", ":nativeCompile",
                    Logging.getLogger(NativeImageOutputTest.class), BuildProgress.Step.COMPILE);
            try (step) {
                var failure = assertThrows(GradleException.class, () -> NativeCompile.checkExit(step, status, null));
                assertEquals(status != 137, failure instanceof BuildCancelledException);
            }
            var events = Files.readString(step.logFile().resolveSibling("events.jsonl"));
            assertTrue(events.contains("\"exitCode\":" + status));
            assertEquals(1, events.lines().filter(line -> line.contains("\"status\":\"cancelled\"")
                    || line.contains("\"status\":\"failed\"")).count());
        }
        assertThrows(GradleException.class, () -> NativeCompile.metadataPaths(
                List.of("-H:ReflectionConfigurationFiles=https://example.org/?token=fake")));
    }

    @Test
    void reportsWatchdogSignalsWithoutTheStackDumpOrArguments(@TempDir Path logs) throws IOException {
        var step = new BuildProgress(logs, "linux-aarch64", ":nativeCompile",
                Logging.getLogger(NativeImageOutputTest.class), BuildProgress.Step.COMPILE);
        try (step; var stdout = new NativeImageOutput(step)) {
            stdout.write("=== Image generator watchdog detected no activity. Dumping stack traces.\n".getBytes(UTF_8));
            stdout.write("    at private.application.Main.build(Main.java:15)\n".getBytes(UTF_8));
            stdout.write("=== Image generator watchdog is aborting image generation. -H:SomeFlag\n".getBytes(UTF_8));
        }
        var events = Files.readString(step.logFile().resolveSibling("events.jsonl"));
        assertTrue(events.contains("Native Image builder watchdog detected no activity."));
        assertTrue(events.contains("Native Image builder watchdog is aborting image generation."));
        assertFalse(events.contains("private.application"));
        assertFalse(events.contains("SomeFlag") || events.contains("Dumping"));
    }

    @Test
    void recordsOnlyKnownPhasesAndKeepsSplitDiagnosticsSafe(@TempDir Path logs) throws IOException {
        var step = new BuildProgress(logs, "linux-x64", ":nativeCompile",
                Logging.getLogger(NativeImageOutputTest.class), BuildProgress.Step.COMPILE);
        try (step) {
            var stderr = new NativeImageOutput(step);
            try (stderr; var stdout = new NativeImageOutput(step)) {
                stdout.write("[2/8] Performing ana".getBytes(UTF_8));
                stdout.flush();
                stderr.write("Error: --pass".getBytes(UTF_8));
                stderr.flush();
                stdout.write("lysis... [***]\r\n[2/8] Performing analysis... [*****]\n".getBytes(UTF_8));
                stderr.write("word hidden-value\n".getBytes(UTF_8));
                stderr.write("[2/8] Performing analysis... [***]\n".getBytes(UTF_8));
                stdout.write("[4/8] Unrecognized phase...\n".getBytes(UTF_8));
                stdout.write("-----BEGIN PRIVATE KEY-----\nhidden-value\n-----END PRIVATE KEY-----\n".getBytes(UTF_8));
                stdout.write(("hidden-value" + "x".repeat(20_000) + "\n").getBytes(UTF_8));
                for (var b : "\u001b[31mError:\u001b[0m missing café".getBytes(UTF_8)) {
                    stderr.write(b);
                }
            }
            assertEquals("Error: missing café", stderr.error());
            step.exitCode(1);
        }
        var text = Files.readString(step.logFile());
        var events = Files.readString(step.logFile().resolveSibling("events.jsonl"));
        assertTrue(text.contains("Error: missing café"));
        assertTrue(text.contains("[redacted]"));
        assertFalse((text + events).contains("hidden-value"));
        assertFalse((text + events).contains("\u001b"));
        assertEquals(1, events.lines().filter(line -> line.contains("Performing analysis")).count());
        assertTrue(events.contains("\"completed\":2"));
        assertTrue(events.contains("\"total\":8"));
        assertTrue(events.contains("\"unit\":\"phases\""));
        assertFalse(events.contains("Unrecognized phase"));
    }
}
