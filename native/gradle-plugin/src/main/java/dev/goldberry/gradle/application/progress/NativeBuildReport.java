package dev.goldberry.gradle.application.progress;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;

import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.build.event.BuildEventsListenerRegistry;
import org.gradle.tooling.events.FinishEvent;
import org.gradle.tooling.events.OperationCompletionListener;
import org.gradle.tooling.events.task.TaskFinishEvent;
import org.gradle.tooling.events.task.TaskSkippedResult;
import org.gradle.tooling.events.task.TaskSuccessResult;

import dev.goldberry.gradle.application.progress.BuildProgress.Step;

/// One application build's reports. The service is recreated on configuration-cache reuse.
public abstract class NativeBuildReport implements BuildService<NativeBuildReport.Parameters>,
        OperationCompletionListener, AutoCloseable {
    public interface Parameters extends BuildServiceParameters {
        DirectoryProperty getLogsRoot();
        Property<String> getProjectPath();
        Property<String> getHost();
        ListProperty<String> getTargets();
    }

    private record TaskTarget(String task, String target) {}

    private static final Logger LOGGER = Logging.getLogger(NativeBuildReport.class);
    private final UUID build = UUID.randomUUID();
    private final Map<String, BuildLog> logs = new LinkedHashMap<>();
    private final Set<TaskTarget> reported = new HashSet<>();
    private final Map<TaskTarget, BuildProgress> running = new LinkedHashMap<>();

    @Inject
    protected abstract ObjectFactory getObjects();

    /// Attaches native tasks and Gradle's completion events to the same service.
    public static void register(Project project, BuildEventsListenerRegistry events,
            Provider<String> host, Provider<List<String>> targets) {
        var report = project.getGradle().getSharedServices().registerIfAbsent(
                "goldberryNativeReport" + project.getPath(), NativeBuildReport.class, spec -> {
                    var parameters = spec.getParameters();
                    parameters.getLogsRoot().set(project.getLayout().getBuildDirectory().dir("goldberry/logs"));
                    parameters.getProjectPath().set(project.getPath());
                    parameters.getHost().set(host);
                    parameters.getTargets().set(targets);
                });
        events.onTaskCompletion(report);
        project.getTasks().register("goldberryReplayBuild", ReplayBuild.class, task -> {
            task.setGroup("help");
            task.setDescription("Replays native build events for --build-id=<UUID>.");
            task.getLogsRoot().set(project.getLayout().getBuildDirectory().dir("goldberry/logs"));
        });
        project.getTasks().withType(ReportingTask.class).configureEach(task -> {
            task.usesService(report);
            task.getBuildReport().set(report);
        });
        // These tasks have no in-action progress. Gradle supplies their terminal outcome.
        for (var name : List.of("goldberryNativeApplicationJar", "goldberryNativeResourceMetadata",
                "goldberryCrossResourceMetadata",
                "nativeImageMetadata", "nativeRun", "goldberryPrepareTargetBuild", "goldberryPreparePackageTargets")) {
            project.getTasks().named(name).configure(task -> {
                task.usesService(report);
                task.doFirst(current -> report.get().begin(current.getPath(), current.getName()));
            });
        }
    }

    private BuildProgress open(TaskTarget key, Logger logger, Step step) throws IOException {
        var log = logs.get(key.target());
        if (log == null) {
            log = new BuildLog(getParameters().getLogsRoot().get().getAsFile().toPath(), build, key.target(),
                    getObjects().newInstance(BuildConsole.class));
            logs.put(key.target(), log);
        }
        return new BuildProgress(log, key.task(), logger::lifecycle, logger::info, Clock.systemUTC(), step, null);
    }

    synchronized BuildProgress start(String target, String task, Logger logger, Step step) throws IOException {
        var key = new TaskTarget(task, target);
        var progress = open(key, logger, step);
        reported.add(key);
        return progress;
    }

    private synchronized void begin(String path, String name) {
        var step = step(name);
        try {
            for (var target : targets(name, step)) {
                var key = new TaskTarget(path, target);
                running.put(key, open(key, LOGGER, step));
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Override
    public synchronized void onFinish(FinishEvent event) {
        if (!(event instanceof TaskFinishEvent task)) {
            return;
        }
        var path = task.getDescriptor().getTaskPath();
        var split = path.lastIndexOf(':');
        if (split < 0 || !path.substring(0, Math.max(1, split)).equals(getParameters().getProjectPath().get())) {
            return;
        }
        var name = path.substring(split + 1);
        var step = step(name);
        if (step == null) {
            return;
        }
        var result = task.getResult();
        try {
            for (var target : targets(name, step)) {
                var key = new TaskTarget(path, target);
                if (!reported.add(key)) {
                    continue;
                }
                // Cache hits, skips and validation failures never reach a task action.
                try (var progress = running.containsKey(key) ? running.remove(key) : open(key, LOGGER, step)) {
                    var status = "failed";
                    if (result instanceof TaskSuccessResult success) {
                        status = success.isFromCache() ? "cached" : success.isUpToDate() ? "up-to-date" : "success";
                    } else if (result instanceof TaskSkippedResult) {
                        status = "skipped";
                    }
                    progress.outcome(status, result.getEndTime() - result.getStartTime());
                }
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private List<String> targets(String name, Step step) {
        return step == Step.COLLECT || step == Step.PREPARE || name.equals("goldberryResolveNativeLibraries")
                || name.startsWith("goldberryCross")
                ? getParameters().getTargets().get() : List.of(getParameters().getHost().get());
    }

    private static Step step(String name) {
        return switch (name) {
            case "goldberryResolveNativeLibraries", "goldberryResolveHostLibraries" -> Step.RESOLVE;
            case "goldberryNativeApplicationJar" -> Step.WEAVE;
            case "goldberryStageNativeResources" -> Step.STAGE;
            case "goldberryNativeResourceMetadata", "goldberryCrossResourceMetadata" -> Step.METADATA;
            case "nativeImageMetadata" -> Step.TRACE;
            case "nativeCompile", "goldberryCrossNativeImage" -> Step.COMPILE;
            case "nativeRun" -> Step.RUN;
            case "nativeDistribution", "goldberryCrossCompile" -> Step.DISTRIBUTE;
            case "nativePackageDeb" -> Step.PACKAGE;
            case "nativePackageMsi" -> Step.MSI;
            case "nativePackageDmg" -> Step.DMG;
            case "nativeVerify" -> Step.VERIFY;
            case "goldberryPrepareTargetBuild", "goldberryPreparePackageTargets" -> Step.PREPARE;
            case "goldberryBuildTargets", "goldberryPackageTargets" -> Step.COLLECT;
            default -> null;
        };
    }

    @Override
    public synchronized void close() throws IOException {
        for (var progress : running.values()) {
            progress.cancelled();
        }
        for (var log : logs.values()) {
            var project = LogRedaction.line(getParameters().getProjectPath().get());
            LOGGER.lifecycle("[{}] Goldberry project {} ({}). See goldberry/logs/{}/{}/build.log in the build directory.",
                    log.target, project, log.summary(), log.id, log.target);
            log.console.artifacts(log.target, LOGGER::lifecycle);
        }
    }
}
