package dev.goldberry.gradle.application.packaging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.ReportingTask;

/// Stages the selected host outputs as a relocatable directory, excluding compiler intermediates.
@DisableCachingByDefault(because = "Local copies must preserve host permissions")
public abstract class NativeDistribution extends DefaultTask implements ReportingTask {
    @Input
    public abstract Property<String> getTarget();

    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getExecutable();

    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getLibraries();

    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getApplicationLibraries();

    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getResources();

    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getNotices();

    @OutputDirectory
    public abstract DirectoryProperty getDistribution();

    @TaskAction
    public void stage() throws IOException {
        var target = getTarget().get();
        try (var progress = start(target, BuildProgress.Step.DISTRIBUTE)) {
            stageDistribution();
            progress.success();
        }
    }

    /// Copies the executable and selected runtime files before reporting a successful distribution.
    protected void stageDistribution() throws IOException {
        var target = getTarget().get();
        var output = getDistribution().get().getAsFile().toPath();
        ArchiveFiles.removeOutput(output);
        var executable = getExecutable().get().getAsFile().toPath();
        if (!Files.isRegularFile(executable, LinkOption.NOFOLLOW_LINKS) || Files.size(executable) == 0
                || (!target.equals("windows-x64") && !Files.isExecutable(executable))) {
            throw new IOException("Expected a runnable host executable at " + executable);
        }
        ArchiveFiles.publish(output, (temporary, result) -> {
            Files.copy(executable, result.resolve(executable.getFileName()));
            copy(getLibraries(), result.resolve("goldberry-libs"));
            copy(getResources(), result.resolve("resources"));
            copy(getNotices(), result.resolve("notices"));
            copy(getApplicationLibraries(), result);
            return executable.getFileName().toString();
        });
    }

    private static void copy(DirectoryProperty source, Path destination) throws IOException {
        if (source.isPresent()) {
            ArchiveFiles.copyTree(source.get().getAsFile().toPath(), destination);
        }
    }
}
