package dev.goldberry.natives.webview.process;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.NativePlatform;

/// A child JVM's exit status and merged diagnostics.
record ProbeProcess(int exit, String text) {
    static ProcessBuilder command(Class<?> probe) {
        assumeTrue(
                NativePlatform.current().os() == NativePlatform.OperatingSystem.LINUX, "the probe pumps GLib on Linux");
        assumeTrue(
                System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null, "a page needs a display");
        var library = System.getProperty(NativeLibrary.LIBRARY_PATH_PROPERTY);
        assumeTrue(library != null && !library.isBlank(), "no libgoldberry for this run");
        return new ProcessBuilder(
                ProcessHandle.current().info().command().orElseThrow(),
                "--enable-native-access=ALL-UNNAMED",
                "-D" + NativeLibrary.LIBRARY_PATH_PROPERTY + "=" + library,
                "-cp",
                System.getProperty("java.class.path"),
                probe.getName());
    }

    static ProbeProcess run(Path dir, ProcessBuilder command, int seconds) throws IOException, InterruptedException {
        var log = dir.resolve("probe.log");
        var process =
                command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        boolean finished;
        try {
            finished = process.waitFor(seconds, TimeUnit.SECONDS);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertTrue(process.waitFor(5, TimeUnit.SECONDS), "could not terminate the probe");
            }
        }
        var text = Files.readString(log);
        assertTrue(finished, () -> "the probe did not finish:\n" + text);
        return new ProbeProcess(process.exitValue(), text);
    }
}
