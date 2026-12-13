package dev.goldberry.gradle.application.nativeimage;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Builds an executable with the host's embedded or adjacent native libraries.
@DisableCachingByDefault(because = "Native Image uses the host toolchain and linker")
public abstract class NativeCompile extends DefaultTask {
    private static final String METADATA_DIRECTORIES = "-H:ConfigurationFileDirectories=";
    private static final Pattern METADATA_OPTION = Pattern.compile(
            "-H:(?:ConfigurationFileDirectories|[A-Za-z]+ConfigurationFiles)=(.+)");

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getModulePath();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getNativeClassifiers();

    /// Verified libraries for a dynamic build. Absent when embedding classifier resources.
    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getDynamicLibraries();

    @Input
    public abstract Property<String> getModuleName();

    @Input
    public abstract Property<String> getMainClass();

    @Input
    public abstract Property<Boolean> getWindows();

    @Input
    public abstract ListProperty<String> getNativeAccessArguments();

    @Input
    public abstract ListProperty<String> getCompilerArguments();

    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getGeneratedMetadata();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getExplicitMetadata();

    @Internal
    public abstract DirectoryProperty getGraalvmHome();

    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getGraalvmFiles();

    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    @OutputFile
    public abstract RegularFileProperty getExecutable();

    /// The private library directory owned by this task, cleared when switching to embedded mode.
    @OutputDirectory
    public abstract DirectoryProperty getLibraryOutput();

    @Inject
    protected abstract FileSystemOperations getFiles();

    @Inject
    protected abstract ExecOperations getProcesses();

    static List<String> metadataPaths(List<String> arguments) {
        var files = new ArrayList<String>();
        for (var argument : arguments) {
            var match = METADATA_OPTION.matcher(argument);
            if (match.matches()) {
                files.addAll(Arrays.asList(match.group(1).split(",")));
            }
        }
        return files;
    }

    @TaskAction
    public void compile() throws IOException {
        var compiler = GraalVm.nativeImage(getGraalvmHome().get().getAsFile(), getWindows().get());
        var output = getExecutable().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        Files.deleteIfExists(output);
        var args = new ArrayList<>(GraalVm.moduleArguments(getModulePath(), getModuleName().get(), getMainClass().get()));
        var dynamic = getDynamicLibraries().isPresent();
        if (!dynamic) {
            args.addAll(List.of("-cp", getNativeClassifiers().getAsPath()));
        }
        args.addAll(getNativeAccessArguments().get());
        args.addAll(getCompilerArguments().get());
        ArchiveFiles.removeOutput(getLibraryOutput().get().getAsFile().toPath());
        if (dynamic) {
            args.add("-Dgoldberry.dynamicLibraries=true");
            args.add("--initialize-at-build-time=dev.goldberry.packaging.NativeDirectory");
            getFiles().copy(copy -> {
                copy.from(getDynamicLibraries());
                copy.into(getLibraryOutput());
            });
        }
        args.add(METADATA_DIRECTORIES + getGeneratedMetadata().get().getAsFile().getAbsolutePath());
        var outputName = output.toString();
        args.addAll(List.of("-o", getWindows().get() ? outputName.substring(0, outputName.length() - 4) : outputName));
        getProcesses().exec(process -> {
            process.executable(compiler);
            process.workingDir(getWorkingDirectory().get().getAsFile());
            process.args(args);
        });
        if (!Files.isRegularFile(output)) {
            throw new GradleException("Native Image completed without producing " + output);
        }
    }
}
