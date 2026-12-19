package dev.goldberry.gradle.application.guest;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.UUID;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.dependencies.GuestRepository;
import dev.goldberry.gradle.application.guest.library.LinuxRuntime;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestTarget;
import dev.goldberry.gradle.application.guest.workspace.GuestWorkspace;
import dev.goldberry.gradle.application.progress.RedactedOutput;

/// Runs a project-selected build on a disposable snapshot of a prepared Linux disk.
@UntrackedTask(because = "Each guest build owns a new VM, job directory and test reports")
public abstract class LinuxGuestBuild extends GuestEngineTask {
    /// Allow one memory-intensive emulated compiler per Gradle invocation.
    public abstract static class Lease implements BuildService<BuildServiceParameters.None> {}

    @Internal
    public abstract Property<GuestPlan> getPlan();

    @Internal
    abstract Property<LinuxBackend> getBackend();

    @Internal
    public abstract DirectoryProperty getRootDirectory();

    @Internal
    public abstract DirectoryProperty getJobs();

    @Internal
    public abstract ListProperty<File> getBuildDirectories();

    @Internal
    public abstract ListProperty<File> getProjectDirectories();

    @Internal
    public abstract DirectoryProperty getApplicationDirectory();

    @Internal
    public abstract Property<GuestRepository> getRepository();

    @Internal
    public abstract Property<Boolean> getNativeImage();

    @Internal
    public abstract ListProperty<String> getSmokeArgs();

    @Internal
    public abstract ListProperty<String> getWorkspaceInputs();

    @Internal
    public abstract Property<String> getBuildTask();

    @Internal
    public abstract Property<String> getExecutable();

    @Internal
    public abstract DirectoryProperty getImage();

    @Inject
    protected abstract ExecOperations getExecOperations();

    // Check the custom contract before scheduling disk preparation or resolving host artifacts.
    void requireCustomBuild() {
        var name = getBuildTask().getOrElse("");
        if (name.isBlank() || name.equals(GuestPackage.TASK) || getWorkspaceInputs().get().isEmpty()) {
            throw new GradleException("Linux ARM64 requires a custom goldberry.execution.buildTask and workspaceInputs.");
        }
        GuestContext.task(getPlan().get().applicationProject(), name);
    }

    /// Only a matching report and runnable distribution returned after shutdown count as a successful build.
    @TaskAction
    public void build() throws IOException {
        var plan = getPlan().get();
        var backend = getBackend().get();
        backend.requireHost(getHostClassifier().get(), plan);
        var target = plan.profile().target();
        if (target == GuestTarget.LINUX_ARM64) {
            requireCustomBuild();
        }
        var task = GuestContext.task(plan.applicationProject(), getBuildTask().getOrElse(""));
        if (!getImage().isPresent() || !Files.isDirectory(getImage().get().getAsFile().toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw new GradleException("Set -P" + PrepareLinuxGuest.properties(target) + ".image=<prepared directory>.");
        }
        var executable = GuestWorkspace.relative(getExecutable().get());
        var job = UUID.randomUUID();
        var parent = Files.createDirectories(getJobs().get().getAsFile().toPath());
        var directory = Files.createDirectory(parent.resolve(job.toString()),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        var workspace = directory.resolve("workspace");
        try {
            var root = getRootDirectory().get().getAsFile().toPath();
            var inputs = getWorkspaceInputs().get();
            var automatic = getBuildTask().get().equals(GuestPackage.TASK);
            if (automatic) {
                inputs = GuestWorkspace.conventional(root, getProjectDirectories().get(),
                        getApplicationDirectory().get().getAsFile().toPath(), plan.nativePlan(), inputs);
            }
            GuestWorkspace.stage(root, workspace, getBuildDirectories().get().stream().map(File::toPath).toList(), inputs);
            if (automatic) {
                GuestBootstrap.stage(workspace, getRepository().get(), getNativeImage().get());
            }
            GuestContext.write(workspace, GuestContext.request(plan, job.toString(), task, executable.toString(),
                    getNativeImage().get(), getSmokeArgs().get()));
            var launcher = launcher();
            var execution = "Running " + task + " on " + getHostClassifier().get() + " in a " + target.id()
                    + " guest with " + backend.description + " (emulation policy " + plan.emulation() + ").";
            getLogger().lifecycle("{} Logs in {}", execution, directory);
            try (var log = Files.newBufferedWriter(directory.resolve("gradle.log"), StandardOpenOption.CREATE_NEW);
                    var stdout = output(log);
                    var stderr = output(log)) {
                log.write(execution + "\n");
                log.flush();
                var result = getExecOperations().exec(spec -> {
                    spec.setWorkingDir(directory);
                    spec.setEnvironment(Map.of("HOME", directory.toString(), "PATH", "/usr/bin:/bin", "LC_ALL", "C.UTF-8"));
                    spec.commandLine(launcher, backend.prefix + "cloud-build",
                            getImage().get().getAsFile(), task, job.toString());
                    spec.setStandardOutput(stdout);
                    spec.setErrorOutput(stderr);
                    spec.setIgnoreExitValue(true);
                });
                if (result.getExitValue() != 0) {
                    throw new GradleException("Linux guest build failed with exit " + result.getExitValue()
                            + ". Check console.log and gradle.log in " + directory);
                }
            }
            var output = directory.resolve("result");
            verify(output, job, task, executable, target);
            var inspection = LinuxRuntime.inspect(target, output.resolve("distribution"), executable,
                    automatic && getNativeImage().get());
            Files.writeString(directory.resolve("linux-elf.txt"), inspection, StandardOpenOption.CREATE_NEW);
            getLogger().lifecycle("{} distribution and test reports in {}", target.id(), output);
        } finally {
            ArchiveFiles.removeOutput(workspace);
        }
    }

    private RedactedOutput output(BufferedWriter log) {
        return new RedactedOutput() {
            @Override
            protected void line(String text) throws IOException {
                log.write(text + "\n");
                log.flush();
                getLogger().info("{}", text);
            }
        };
    }

    static void verify(Path output, UUID job, String task, Path executable, GuestTarget target) throws IOException {
        var report = output.resolve("report.txt");
        var expected = job + " " + target.id() + " " + task + " passed\n";
        if (!Files.isRegularFile(report, LinkOption.NOFOLLOW_LINKS) || Files.size(report) != expected.length()
                || !Files.readString(report).equals(expected)) {
            throw new IOException("Missing or mismatched Linux guest report for " + job);
        }
        var distribution = output.resolve("distribution").toRealPath();
        var binary = distribution.resolve(executable);
        if (!Files.isRegularFile(binary, LinkOption.NOFOLLOW_LINKS) || !binary.toRealPath().startsWith(distribution)
                || Files.size(binary) == 0 || !Files.isExecutable(binary)) {
            throw new IOException("Missing or invalid Linux guest executable: " + binary);
        }
        try (var reports = Files.find(output.resolve("reports"), 64, (path, attrs) ->
                attrs.isRegularFile() && attrs.size() > 0)) {
            if (reports.findAny().isEmpty()) {
                throw new IOException("Missing Linux guest test reports in " + output);
            }
        }
    }
}
