package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.gradle.api.BuildCancelledException;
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
import org.gradle.api.tasks.InputFile;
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
import dev.goldberry.gradle.application.cross.CrossBuilder;
import dev.goldberry.gradle.application.cross.CrossCompile;
import dev.goldberry.gradle.application.cross.LinuxCross;
import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.LogRedaction;
import dev.goldberry.gradle.application.progress.ReportingTask;
import dev.goldberry.gradle.application.progress.ToolCancellation;

/// Builds an executable with the selected target's embedded, adjacent or statically linked libraries.
@DisableCachingByDefault(because = "Native Image uses the host toolchain and linker")
public abstract class NativeCompile extends DefaultTask implements ReportingTask {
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

    /// Verified link inputs and layout tables. Only present in a static build.
    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getStaticLibraries();

    @Input
    public abstract Property<String> getTarget();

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

    /// Only the owner and logical paths affect the executable. Staged bytes can change independently.
    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getResourceIndex();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getExplicitMetadata();

    @Internal
    public abstract DirectoryProperty getGraalvmHome();

    /// The prepared target measurements. Absent for every native host build.
    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getCrossAbi();

    /// The target's Linux C toolchain checked on each Mac or Windows cross-build.
    @Internal
    public abstract DirectoryProperty getLinuxSysroot();

    @Optional @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getWindowsCrt();

    @Optional @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getWindowsSdk();

    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getGraalvmFiles();

    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    @OutputFile
    public abstract RegularFileProperty getExecutable();

    /// The private library directory owned by this task, cleared when leaving dynamic mode.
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
                LogRedaction.checkArguments(List.of(argument));
                files.addAll(Arrays.asList(match.group(1).split(",")));
            }
        }
        return files;
    }

    @TaskAction
    public void compile() throws IOException {
        try (var progress = start(getTarget().get(), BuildProgress.Step.COMPILE)) {
            LogRedaction.checkArguments(getCompilerArguments().get());
            buildExecutable(progress);
            progress.executable(getExecutable().get().getAsFile().toPath());
        }
    }

    private void buildExecutable(BuildProgress progress) throws IOException {
        var tool = GraalVm.nativeImage(getGraalvmHome().get().getAsFile(), getWindows().get());
        progress.compiler(tool.javaVersion());
        var output = getExecutable().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        Files.deleteIfExists(output);
        var args = new ArrayList<>(GraalVm.moduleArguments(getModulePath(), getModuleName().get(), getMainClass().get()));
        var dynamic = getDynamicLibraries().isPresent();
        var linked = getStaticLibraries().isPresent();
        if (!dynamic && !linked) {
            args.addAll(List.of("-cp", getNativeClassifiers().getAsPath()));
        }
        args.addAll(getNativeAccessArguments().get());
        args.addAll(getCompilerArguments().get());
        if (getResourceIndex().isPresent()) {
            args.add("-Dgoldberry.externalResources=" + getResourceIndex().get().getAsFile());
            args.add("--initialize-at-build-time=dev.goldberry.assets.ApplicationResources");
        }
        ArchiveFiles.removeOutput(getLibraryOutput().get().getAsFile().toPath());
        if (dynamic || linked) {
            args.add("--initialize-at-build-time=dev.goldberry.natives.packaging.NativeDirectory");
        }
        if (linked) {
            var libraries = getStaticLibraries().get().getAsFile().toPath();
            if (Files.exists(libraries.resolve("core/libgoldberry-webview.a"))) {
                getLogger().lifecycle("Static linkage excludes WebView to keep its system engine optional. "
                        + "Use embedded or dynamic linkage to package the WebView shim.");
            }
            StaticLink.configure(args, getTarget().get(), libraries, getTemporaryDir().toPath().resolve("link"),
                    tool.executable().toPath().resolveSibling("javac"), getProcesses());
        } else if (dynamic) {
            args.add("-Dgoldberry.dynamicLibraries=true");
            getFiles().copy(copy -> {
                copy.from(getDynamicLibraries());
                copy.into(getLibraryOutput());
            });
        }
        args.add(METADATA_DIRECTORIES + getGeneratedMetadata().get().getAsFile().getAbsolutePath());
        var cross = getCrossAbi().isPresent();
        if (cross) {
            CrossCompile.checkTargetLibraries(getTarget().get(), getNativeClassifiers());
            if (!getTarget().get().startsWith("linux-")) {
                try {
                    CrossBuilder.link(this, args, output);
                    progress.exitCode(0);
                    return;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    progress.cancelled();
                    throw new BuildCancelledException("Cross-compilation cancelled.");
                }
            }
        }
        var outputName = output.toString();
        args.addAll(List.of("-o", getTarget().get().equals("windows-x64")
                ? outputName.substring(0, outputName.length() - 4) : outputName));
        var workspace = getTemporaryDir().toPath().resolve(getTarget().get());
        var compiler = cross ? LinuxCross.configure(getGraalvmHome().get().getAsFile().toPath(), getTarget().get(),
                getCrossAbi().get().getAsFile().toPath().getParent(),
                workspace, getWorkingDirectory().get().getAsFile(), args,
                getLinuxSysroot().getAsFile().map(File::toPath).getOrNull())
                : tool.executable();
        var stdout = new NativeImageOutput(progress);
        var stderr = new NativeImageOutput(progress);
        int exit;
        try (stdout; stderr) {
            exit = getProcesses().exec(process -> {
                process.executable(compiler);
                if (cross) {
                    LinuxCross.prepareEnvironment(process.getEnvironment());
                    var privateHome = workspace.resolve("host").toString();
                    process.environment("JAVA_HOME", privateHome);
                    process.environment("GRAALVM_HOME", privateHome);
                }
                process.workingDir(getWorkingDirectory().get().getAsFile());
                process.args(args);
                process.setStandardOutput(stdout);
                process.setErrorOutput(stderr);
                process.setIgnoreExitValue(true);
            }).getExitValue();
        } catch (RuntimeException failure) {
            if (ToolCancellation.requested(failure)) {
                progress.cancelled();
                throw new BuildCancelledException("Native Image compilation cancelled.");
            }
            throw new GradleException("Cannot run Native Image. Check goldberry.graalvmHome and the host toolchain.");
        }
        checkExit(progress, exit, stderr.error() != null ? stderr.error() : stdout.error());
        if (!Files.isRegularFile(output)) {
            throw new GradleException("Native Image completed without producing " + output);
        }
    }

    static void checkExit(BuildProgress progress, int exit, String diagnostic) throws IOException {
        progress.exitCode(exit);
        if (ToolCancellation.requested(exit)) {
            progress.cancelled();
            throw new BuildCancelledException("Native Image compilation cancelled.");
        }
        if (exit != 0) {
            throw new GradleException("Native Image failed with exit code " + exit + "."
                    + (diagnostic == null ? "" : " " + diagnostic));
        }
    }
}
