package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.nio.file.Files;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// Separates application assets from the compiler's JAR and resource index.
@CacheableTask
public abstract class StageNativeResources extends DefaultTask {
    static final String JAR = "application.jar";
    static final String INDEX = "external.list";

    /// Absent in embedded mode, which uses the original woven JAR.
    @InputFile
    @Optional
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getWovenJar();

    @Input
    public abstract Property<String> getModuleName();

    @Input
    public abstract ListProperty<String> getNativeResources();

    @Input
    public abstract ListProperty<String> getExternal();

    @OutputDirectory
    public abstract DirectoryProperty getImageInputs();

    @OutputDirectory
    @Optional
    public abstract DirectoryProperty getResourceDirectory();

    @Internal
    public abstract Property<String> getTarget();

    @Internal
    public abstract DirectoryProperty getLogsRoot();

    @TaskAction
    public void stage() throws IOException {
        if (!getResourceDirectory().isPresent()) {
            return;
        }
        var inputs = getImageInputs().get().getAsFile().toPath();
        var assets = getResourceDirectory().get().getAsFile().toPath();
        ArchiveFiles.removeOutput(inputs);
        ArchiveFiles.removeOutput(assets);
        if (!getWovenJar().isPresent()) {
            return;
        }
        var logs = getLogsRoot().get().getAsFile().toPath();
        try (var progress = new BuildProgress(logs, getTarget().get(), getPath(), getLogger(), BuildProgress.Step.STAGE)) {
            Files.createDirectories(inputs);
            ArchiveFiles.publish(assets, (temporary, result) -> {
                var paths = ResourcePlacement.stage(getWovenJar().get().getAsFile().toPath(),
                        inputs.resolve(JAR), result, getNativeResources().get(), getExternal().get());
                Files.writeString(inputs.resolve(INDEX), getModuleName().get() + "\n" + String.join("\n", paths));
                progress.progress(paths.size(), paths.size());
                return "";
            });
            progress.success();
        }
    }
}
