package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/// Runs the woven application on the GraalVM JVM and records observations for review.
@UntrackedTask(because = "A trace depends on the application paths exercised during this run")
public abstract class NativeImageMetadata extends NativeApplicationExec {

    @Internal
    public abstract ConfigurableFileCollection getModulePath();

    @Internal
    public abstract ConfigurableFileCollection getNativeClassifiers();

    @Internal
    public abstract Property<String> getModuleName();

    @Internal
    public abstract Property<String> getMainClass();

    @Internal
    public abstract Property<Boolean> getWindows();

    @Internal
    public abstract ListProperty<String> getJvmArguments();

    @Internal
    public abstract DirectoryProperty getGraalvmHome();

    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    @Internal
    public abstract DirectoryProperty getOutputDirectory();

    @Inject
    protected abstract FileSystemOperations getFiles();

    @TaskAction
    public void trace() throws IOException {
        var home = getGraalvmHome().get().getAsFile();
        var windows = getWindows().get();
        GraalVm.nativeImage(home, windows);
        var output = getOutputDirectory().get().getAsFile();
        getFiles().delete(delete -> delete.delete(output));
        var args = new ArrayList<>(getJvmArguments().get());
        args.add("-agentlib:native-image-agent=config-output-dir=" + output.getAbsolutePath());
        args.addAll(List.of("-cp", getNativeClassifiers().getAsPath()));
        args.addAll(GraalVm.moduleArguments(getModulePath(), getModuleName().get(), getMainClass().get()));
        args.addAll(getApplicationArguments().get());
        getProcesses().exec(process -> {
            process.executable(new File(home, windows ? "bin/java.exe" : "bin/java"));
            process.workingDir(getWorkingDirectory().get().getAsFile());
            process.args(args);
        });
    }
}
