package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import org.gradle.api.logging.Logger;

/// Reports one native build step on the task thread. Close after recording success
/// to avoid publishing a successful result for a failed or interrupted step.
public final class BuildProgress implements AutoCloseable {
    public enum Step {
        WEAVE("weave-native-application", "Weave application models",
                "Check model declarations and the application's weaver classpath."),
        METADATA("native-resource-metadata", "Generate resource metadata",
                "Check the application JAR, native classifiers and resource patterns."),
        TRACE("native-image-metadata", "Trace native image metadata",
                "Check the tracing agent and application launch arguments."),
        RUN("native-run", "Run native executable", "Check the executable and its companion files."),
        RESOLVE("resolve-native-libraries", "Resolve native libraries",
                "Check the selected archive and its trusted SHA-256 manifest."),
        STAGE("stage-native-resources", "Stage application resources",
                "Check goldberry.compiler.resources and the paths in the application JAR."),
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
        SIGN_WINDOWS("native-sign-windows", "Sign Windows executable and libraries",
                "Check SignTool, the code-signing certificate and the timestamp service."),
        SIGN_MSI("native-sign-msi", "Sign MSI",
                "Check the installer certificate and Authenticode timestamp."),
        SIGN_APP("native-sign-app", "Sign macOS application",
                "Check the Developer ID Application identity and the nested code signatures."),
        SIGN_DMG("native-sign-dmg", "Sign DMG",
                "Check the disk image signature and Developer ID Application identity."),
        NOTARIZE("native-notarize", "Notarize DMG",
                "Check the notarytool keychain profile and the notarization result."),
        VERIFY("native-verify", "Verify installer",
                "Check the checksum and rebuild from the staged application with nativePackage."),
        PREPARE("prepare-native-targets", "Prepare native targets",
                "Check the selected targets, signing settings and Git revision."),
        DISPATCH("hosted-dispatch", "Dispatch hosted build",
                "Check the pushed revision, repository and workflow permissions."),
        QUEUE("hosted-queue", "Wait for hosted build", "Check the workflow and runner availability."),
        TRANSFER("hosted-transfer", "Download hosted artifact",
                "Check the runner's artifact and retry collection."),
        SMOKE("native-smoke", "Check smoke test evidence",
                "Check the hosted smoke result, revision and smoke.log."),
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
    private final BuildLog log;
    private final Consumer<String> console;
    private final Consumer<String> info;
    private final Clock clock;
    private final Instant start;
    private boolean finished;

    /// Starts a new attempt in its own directory below the project's native build logs.
    public BuildProgress(Path logsRoot, String target, String taskPath, Logger logger) throws IOException {
        this(logsRoot, target, taskPath, logger, Step.RESOLVE);
    }

    public BuildProgress(Path logsRoot, String target, String taskPath, Logger logger, Step step) throws IOException {
        this(new BuildLog(logsRoot, UUID.randomUUID(), target), taskPath, logger::lifecycle, logger::info,
                Clock.systemUTC(), step, null);
    }

    BuildProgress(Path logsRoot, String target, String taskPath, Consumer<String> console, Clock clock, Step step)
            throws IOException {
        this(new BuildLog(logsRoot, UUID.randomUUID(), target), taskPath, console, console, clock, step, null);
    }

    BuildProgress(BuildLog log, String taskPath, Consumer<String> console, Consumer<String> info,
            Clock clock, Step step, String parent) throws IOException {
        this.step = step;
        this.log = log;
        this.console = console;
        this.info = info;
        this.clock = clock;
        start = clock.instant();
        event.put("schemaVersion", 1);
        event.put("buildId", log.id);
        event.put("target", log.target);
        event.put("task", taskPath.matches(":[\\p{L}\\p{N}_.:-]+") ? taskPath : "[redacted]");
        event.put("stepId", step.id);
        event.put("parentId", parent);
        emit("started", "");
    }

    /// The plain log for this attempt. The same directory contains `events.jsonl`.
    public Path logFile() {
        return log.file;
    }

    /// A nested operation shares the task's clock, file and target sequence.
    public synchronized BuildProgress child(Step child) throws IOException {
        requireOpen();
        return new BuildProgress(log, (String) event.get("task"), console, info, clock, child, step.id);
    }

    /// Records a short stage name without forwarding the tool's raw command line.
    public synchronized void checkpoint(String message) throws IOException {
        emit("progress", ". " + LogRedaction.line(message));
    }

    /// Records the checked toolchain version without logging its path or command line.
    public synchronized void compiler(String version) throws IOException {
        event.put("tool", "native-image");
        event.put("javaVersion", version.matches("[0-9][0-9a-zA-Z.+_-]*") ? version : "[redacted]");
        emit("progress", ". Using GraalVM for JDK " + event.get("javaVersion") + ".");
    }

    /// Records a known Native Image phase once even when both output streams report it.
    public synchronized void phase(int completed, int total, String label) throws IOException {
        if (completed < 1 || completed > total) {
            throw new IllegalArgumentException("Invalid compiler phase.");
        }
        if (event.get("completed") instanceof Integer previous && previous >= completed) {
            return;
        }
        event.put("completed", completed);
        event.put("total", total);
        event.put("unit", "phases");
        checkpoint(label);
    }

    /// Keeps diagnostic detail in the plain log and Gradle's verbose output.
    public synchronized void toolOutput(String line) throws IOException {
        requireOpen();
        var message = "[" + log.target + "] " + step.title + " | " + LogRedaction.line(line);
        synchronized (log) {
            log.line(clock.instant(), message);
            info.accept(message);
        }
    }

    /// Records a compiler exit status before the terminal event.
    public synchronized void exitCode(int code) throws IOException {
        event.put("exitCode", code);
        emit("progress", ". Process exited with code " + code + ".");
    }

    /// Reports one installer process by its fixed tool name, without paths or arguments.
    public synchronized void toolExit(String tool, int code) throws IOException {
        var name = tool.matches("[a-zA-Z0-9_.-]+") ? LogRedaction.line(tool) : "[redacted]";
        var sample = new LinkedHashMap<>(event);
        sample.put("tool", name);
        sample.put("exitCode", code);
        emit("progress", ". " + name + " exited with code " + code + ".", elapsedMillis(), sample);
    }

    /// Reports bytes received so far. An unknown content length is -1.
    public synchronized void transfer(long completed, long total) throws IOException {
        progress(completed, total, "bytes", new LinkedHashMap<>(event));
    }

    /// Records the bytes received for a hosted artifact.
    public synchronized void downloaded(long bytes) throws IOException {
        event.put("downloadedBytes", bytes);
        emit("progress", ". Downloaded " + bytes + " bytes.");
    }

    /// Records a cache miss before the first request, without exposing the download URL.
    public synchronized void downloading() throws IOException {
        event.put("cache", "miss");
        emit("progress", ". Downloading the selected release archive.");
    }

    /// Records how the verified release input was obtained and its compressed size.
    public synchronized void verified(boolean cached, long bytes) throws IOException {
        event.put("cache", cached ? "hit" : "miss");
        event.put("archiveBytes", bytes);
        emit("progress", ". Verified " + (cached ? "cached" : "downloaded") + " archive (" + bytes + " bytes).");
    }

    /// Reports completed modules or staged files. Pass -1 for an unknown total.
    public synchronized void progress(long completed, long total) throws IOException {
        progress(completed, total, step == Step.RESOLVE ? "modules" : "files", event);
    }

    private void progress(long completed, long total, String unit, Map<String, Object> sample) throws IOException {
        if (completed < 0 || total < -1 || (total >= 0 && completed > total)) {
            throw new IllegalArgumentException("Invalid progress count.");
        }
        sample.put("completed", completed);
        sample.put("total", total < 0 ? null : total);
        sample.put("unit", unit);
        emit("progress", " " + completed + (total < 0 ? "" : " of " + total) + " " + unit, elapsedMillis(), sample);
    }

    /// Records the only successful terminal event.
    public synchronized void success() throws IOException {
        emit("success", "");
    }

    /// Ends work that does not apply to this target.
    public synchronized void skipped() throws IOException {
        emit("skipped", "");
    }

    /// Records the size of the executable only after the compiler produced it.
    public synchronized void executable(Path file) throws IOException {
        event.put("output", LogRedaction.line(log.output(file)));
        executable(Files.size(file));
    }

    /// Records the executable byte count.
    public synchronized void executable(long bytes) throws IOException {
        event.put("executableBytes", bytes);
        emit("success", " (" + bytes + " bytes)");
    }

    /// Records a package only after the step completed successfully.
    public synchronized void artifact(Path file) throws IOException {
        var bytes = Files.size(file);
        var name = LogRedaction.line(file.getFileName().toString());
        event.put("artifactBytes", bytes);
        event.put("artifact", name);
        event.put("output", LogRedaction.line(log.output(file)));
        emit("success", " " + name + " (" + bytes + " bytes)");
    }

    /// Ends interrupted work without overwriting an earlier terminal outcome.
    public synchronized void cancelled() throws IOException {
        if (!finished) {
            emit("cancelled", "");
        }
    }

    synchronized void outcome(String status, long durationMillis) throws IOException {
        emit(status, status.equals("failed") ? ". " + step.remedy : "", Math.max(0, durationMillis), event);
    }

    /// Records a failure for an unfinished attempt without copying exception text into the logs.
    @Override
    public synchronized void close() throws IOException {
        if (!finished) {
            if (Thread.currentThread().isInterrupted()) {
                cancelled();
            } else {
                emit("failed", ". " + step.remedy);
            }
        }
    }

    private void requireOpen() {
        if (finished) {
            throw new IllegalStateException("Native build step already finished.");
        }
    }

    private long elapsedMillis() {
        return Math.max(0, Duration.between(start, clock.instant()).toMillis());
    }

    private void emit(String status, String detail) throws IOException {
        emit(status, detail, elapsedMillis(), event);
    }

    private void emit(String status, String detail, long elapsed, Map<String, Object> sample) throws IOException {
        requireOpen();
        var now = clock.instant();
        var message = "[" + log.target + "] " + step.title + " " + status + detail;
        var failed = status.equals("failed");
        if (failed) {
            message += " See goldberry/logs/" + log.id + "/" + log.target
                    + "/build.log in the build directory.";
        }
        sample.put("timestamp", now.toString());
        sample.put("elapsedMillis", elapsed);
        sample.put("level", failed ? "ERROR" : "LIFECYCLE");
        sample.put("status", status);
        sample.put("message", message);
        synchronized (log) {
            log.event(now, sample);
            finished = !status.equals("started") && !status.equals("progress");
            log.console.event(log.target, sample, console);
        }
    }
}
