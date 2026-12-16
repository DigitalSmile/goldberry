package dev.goldberry.gradle.application.packaging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.ReportingTask;

/// Shared inputs for producing a host package and checking it against the staged application.
@DisableCachingByDefault(because = "Uses the host installer tools")
public abstract class NativePackageTask extends DefaultTask implements ReportingTask {
    @Input
    public abstract Property<InstallerFormat> getFormat();

    @Input
    public abstract Property<String> getTarget();

    @Input
    public abstract Property<String> getExecutableName();

    @Nested
    public abstract Property<NativePackagingOptions> getPackaging();

    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getDistribution();

    @Inject
    protected abstract ExecOperations getProcesses();

    /// Registers the host package lifecycle without resolving installer tools for other builds.
    public static void register(Project project, NativePackagingOptions packaging, Provider<String> target,
            Provider<String> executable, Provider<String> linkage, Provider<Directory> distribution) {
        var tasks = project.getTasks();
        var build = project.getLayout().getBuildDirectory();
        var selected = target.map(InstallerFormat::forTarget);
        var output = build.dir(target.map(host -> "native/nativePackage/" + host));
        packaging.getMacos().getNotarization().convention(packaging.getMacos().getSigning());
        tasks.withType(NativePackageTask.class).configureEach(task -> {
            task.setGroup("distribution");
            task.getTarget().set(target);
            task.getExecutableName().set(executable);
            task.getPackaging().set(packaging);
            var format = task.getFormat();
            task.getDistribution().set(target.flatMap(host -> {
                format.get().requireHost(host, packaging, linkage.get());
                return distribution;
            }));
        });
        for (var format : InstallerFormat.values()) {
            var platform = format.options(packaging);
            platform.getFormats().convention(List.of(format.extension()));
            platform.getSigning().convention(false);
            tasks.register(format.task, Build.class, task -> {
                task.setDescription("Builds the " + format + " and SHA-256 checksum from the staged application.");
                task.getFormat().set(format);
                task.getOutputDirectory().set(output);
                task.getOutputs().upToDateWhen(current -> !((Build) current).signed());
            });
        }
        var packages = tasks.register("nativePackage", task -> {
            task.setGroup("distribution");
            task.setDescription("Builds the native installer for this host.");
            task.dependsOn((Callable<String>) () -> selected.get().task);
        });
        tasks.register("nativeVerify", Verify.class, task -> {
            task.setDescription("Verifies the host package and its checksum against the staged application.");
            task.dependsOn(packages);
            task.getFormat().set(selected);
            task.getPackageDirectory().set(output);
        });
    }

    PackageMetadata metadata() {
        var options = getPackaging().get();
        var icon = options.getIcon().getAsFile().getOrNull();
        return new PackageMetadata(options.getName().get(), options.getIdentifier().get(), options.getVersion().get(),
                options.getVendor().get(), getTarget().get(), getExecutableName().get(), icon == null ? null : icon.toPath());
    }

    boolean signed() {
        return getFormat().get().options(getPackaging().get()).getSigning().get();
    }

    OpenPgp signingKey() {
        return new OpenPgp(getPackaging().get().getLinux().getSigningKey().getOrElse(""));
    }

    /// Creates the package and checksum together in a fresh directory.
    @DisableCachingByDefault(because = "Uses the host installer tools and optional signing identity")
    public abstract static class Build extends NativePackageTask {
        @OutputDirectory
        public abstract DirectoryProperty getOutputDirectory();

        @TaskAction
        public void assemble() throws IOException {
            var format = getFormat().get();
            InstallerTools.report(getProcesses(), start(getTarget().get(), format.step), tools -> {
                var output = getOutputDirectory().get().getAsFile().toPath();
                ArchiveFiles.removeOutput(output);
                var metadata = metadata();
                var installer = format.installer(metadata, getPackaging().get());
                var artifact = ArchiveFiles.publish(output, (work, result) -> {
                    var name = metadata.identifier() + "." + format.extension();
                    var file = result.resolve(name);
                    installer.build(getDistribution().get().getAsFile().toPath(), file, work, tools);
                    Files.writeString(result.resolve(name + ".sha256"), ArchiveFiles.checksum(file));
                    if (format == InstallerFormat.DEB && signed()) {
                        tools.step(BuildProgress.Step.SIGN,
                                child -> signingKey().sign(file, result.resolve(name + ".asc"), child));
                    }
                    return name;
                });
                tools.progress().artifact(artifact);
            });
        }
    }

    /// Rechecks the final bytes even when the packaging task was up to date.
    @DisableCachingByDefault(because = "Verifies the actual deliverable on every invocation")
    public abstract static class Verify extends NativePackageTask {
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getPackageDirectory();

        @TaskAction
        public void verify() throws IOException {
            InstallerTools.report(getProcesses(), start(getTarget().get(), BuildProgress.Step.VERIFY), tools -> {
                var format = getFormat().get();
                var metadata = metadata();
                var installer = format.installer(metadata, getPackaging().get());
                var directory = getPackageDirectory().get().getAsFile().toPath();
                var name = metadata.identifier() + "." + format.extension();
                var file = directory.resolve(name);
                var checksum = directory.resolve(name + ".sha256");
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        || !Files.isRegularFile(checksum, LinkOption.NOFOLLOW_LINKS)
                        || Files.size(checksum) > 4096
                        || !ArchiveFiles.checksum(file).equals(Files.readString(checksum))) {
                    throw new GradleException("Missing package or SHA-256 mismatch for " + file);
                }
                if (format == InstallerFormat.DEB && signed()) {
                    signingKey().verify(file, directory.resolve(name + ".asc"), tools);
                }
                var work = Files.createTempDirectory(getTemporaryDir().toPath(), "verify-");
                try {
                    installer.verify(getDistribution().get().getAsFile().toPath(), file, work, tools);
                } finally {
                    ArchiveFiles.removeOutput(work);
                }
                tools.progress().artifact(file);
            });
        }
    }
}
