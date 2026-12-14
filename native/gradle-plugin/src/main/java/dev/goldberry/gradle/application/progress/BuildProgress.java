package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Consumer;

import groovy.json.JsonOutput;
import org.gradle.api.logging.Logger;

/// Reports one native build step on the task thread. Close after recording success
/// to avoid publishing a successful result for a failed or interrupted step.
public final class BuildProgress implements AutoCloseable {
    public enum Step {
        RESOLVE("resolve-native-libraries", "Resolve native libraries",
                "Check the selected archive and its trusted SHA-256 manifest."),
        STAGE("stage-native-resources", "Stage application resources",
                "Check goldberry.resources and the paths in the application JAR."),
        COMPILE("native-compile", "Build native executable",
                "Check GraalVM for JDK 25, host linker dependencies and Native Image diagnostics."),
        DISTRIBUTE("native-distribution", "Stage native distribution",
                "Check the host executable, libraries and staged resource paths."),
        PACKAGE("native-package-deb", "Build DEB",
                "Check goldberry.packaging and the host dpkg-deb and dpkg-shlibdeps tools."),
        MSI("native-package-msi", "Build MSI",
                "Check WiX, goldberry.packaging.windows and the signing tools for signed builds."),
        DMG("native-package-dmg", "Build DMG",
                "Check the macOS disk image tools, goldberry.packaging.macos and the signing keychain."),
        SIGN("native-sign-deb", "Sign DEB",
                "Check the public fingerprint and the signing key available to the host GnuPG agent."),
        VERIFY("native-verify", "Verify installer",
                "Check the checksum and rebuild from the staged application with nativePackage."),
        COLLECT("collect-native-artifacts", "Collect native artifacts",
                "Check the build revision, package files and smoke result.");

        private final String id;
        private final String title;
        private final String remedy;

        Step(String id, String title, String remedy) {
            this.id = id;
            this.title = title;
            this.remedy = remedy;
        }
    }

    private final Step step;
    private final LinkedHashMap<String, Object> event = new LinkedHashMap<>();
    private final Path logFile;
    private final String target;
    private final Consumer<String> console;
    private final Clock clock;
    private final Instant start;
    private long sequence;
    private boolean finished;

    /// Starts a new attempt in its own directory below the project's native build logs.
    public BuildProgress(Path logsRoot, String target, String taskPath, Logger logger) throws IOException {
        this(logsRoot, target, taskPath, logger, Step.RESOLVE);
    }

    public BuildProgress(Path logsRoot, String target, String taskPath, Logger logger, Step step) throws IOException {
        this(logsRoot, target, taskPath, logger::lifecycle, Clock.systemUTC(), step);
    }

    BuildProgress(Path logsRoot, String target, String taskPath, Consumer<String> console, Clock clock, Step step)
            throws IOException {
        if (!target.matches("[a-z0-9]+-[a-z0-9]+")) {
            throw new IllegalArgumentException("Expected a native target classifier.");
        }
        this.step = step;
        this.target = target;
        this.console = console;
        this.clock = clock;
        start = clock.instant();
        var buildId = UUID.randomUUID().toString();
        logFile = Files.createDirectories(logsRoot.resolve(buildId).resolve(target)).resolve("build.log");
        event.put("schemaVersion", 1);
        event.put("buildId", buildId);
        event.put("target", target);
        event.put("task", taskPath.matches(":[\\p{L}\\p{N}_.:-]+") ? taskPath : "[redacted]");
        event.put("stepId", step.id);
        event.put("parentId", null);
        emit("started", "");
    }

    /// The plain log for this attempt. The same directory contains `events.jsonl`.
    public Path logFile() {
        return logFile;
    }

    /// Records a cache miss before the first request, without exposing the download URL.
    public void downloading() throws IOException {
        event.put("cache", "miss");
        emit("progress", ". Downloading the selected release archive.");
    }

    /// Records how the verified release input was obtained and its compressed size.
    public void verified(boolean cached, long bytes) throws IOException {
        event.put("cache", cached ? "hit" : "miss");
        event.put("archiveBytes", bytes);
        emit("progress", ". Verified " + (cached ? "cached" : "downloaded") + " archive (" + bytes + " bytes).");
    }

    /// Reports completed modules or staged files. Pass -1 for an unknown total.
    public void progress(long completed, long total) throws IOException {
        if (completed < 0 || total < -1 || (total >= 0 && completed > total)) {
            throw new IllegalArgumentException("Invalid progress count.");
        }
        event.put("completed", completed);
        event.put("total", total < 0 ? null : total);
        var unit = step == Step.RESOLVE ? "modules" : "files";
        event.put("unit", unit);
        emit("progress", " " + completed + (total < 0 ? "" : " of " + total) + " " + unit);
    }

    /// Records the only successful terminal event.
    public void success() throws IOException {
        emit("success", "");
    }

    /// Records the size of the executable only after the compiler produced it.
    public void executable(long bytes) throws IOException {
        event.put("executableBytes", bytes);
        emit("success", " (" + bytes + " bytes)");
    }

    /// Records a package only after the step completed successfully.
    public void artifact(Path file) throws IOException {
        var bytes = Files.size(file);
        event.put("artifactBytes", bytes);
        event.put("artifact", file.getFileName().toString());
        emit("success", " " + file.getFileName() + " (" + bytes + " bytes)");
    }

    /// Records a failure for an unfinished attempt without copying exception text into the logs.
    @Override
    public void close() throws IOException {
        if (!finished) {
            if (Thread.currentThread().isInterrupted()) {
                emit("cancelled", "");
            } else {
                emit("failed", ". " + step.remedy);
            }
        }
    }

    private void emit(String status, String detail) throws IOException {
        if (finished) {
            throw new IllegalStateException("Native build step already finished.");
        }
        var now = clock.instant();
        var elapsed = Math.max(0, Duration.between(start, now).toMillis());
        var message = "[" + target + "] " + step.title + " " + status + detail;
        var failed = status.equals("failed");
        if (failed) {
            message += " See goldberry/logs/" + event.get("buildId") + "/" + target
                    + "/build.log in the build directory.";
        }
        event.put("sequence", ++sequence);
        event.put("timestamp", now.toString());
        event.put("elapsedMillis", elapsed);
        event.put("level", failed ? "ERROR" : "LIFECYCLE");
        event.put("status", status);
        event.put("message", message);
        Files.writeString(logFile, now + " " + message + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Files.writeString(logFile.resolveSibling("events.jsonl"), JsonOutput.toJson(event) + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        finished = failed || status.equals("success") || status.equals("cancelled");
        console.accept(message);
    }
}
