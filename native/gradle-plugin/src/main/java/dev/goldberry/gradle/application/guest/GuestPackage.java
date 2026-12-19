package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.api.tasks.testing.Test;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.library.StageNativeLibraries;
import dev.goldberry.gradle.application.guest.workspace.GuestWorkspace;
import dev.goldberry.gradle.application.packaging.NativeDistribution;
import dev.goldberry.gradle.application.progress.LogRedaction;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Stages the selected application's distribution and test evidence inside a disposable guest.
@UntrackedTask(because = "Every guest job must check its own packaged launcher")
public abstract class GuestPackage extends DefaultTask {
    static final String TASK = "goldberryPackageGuest";

    @Internal
    public abstract DirectoryProperty getDistribution();

    @Internal
    public abstract DirectoryProperty getJvmLibraries();

    @Internal
    public abstract DirectoryProperty getTestReports();

    @Internal
    public abstract DirectoryProperty getResult();

    @Internal
    public abstract Property<String> getExecutable();

    @Internal
    public abstract ListProperty<String> getSmokeArgs();

    @Inject
    protected abstract ExecOperations getProcesses();

    static void register(Project project, boolean nativeImage, Provider<List<String>> smokeArgs, Provider<String> executable) {
        var tasks = project.getTasks();
        if (nativeImage) {
            if (project.getPlugins().hasPlugin(NativeBuildTools.ID)) {
                throw new GradleException("Native Build Tools owns native compilation. Set goldberry.execution.buildTask "
                        + "to your own packaging task or use Goldberry's nativeDistribution.");
            }
            project.getExtensions().getByType(GoldberryWeaveExtension.class).getNativeImageArgs().convention(List.of(
                    "-Ob", "-march=compatibility", "--gc=serial", "--parallelism=2", "-J-Xmx3g", "-J-XX:TieredStopAtLevel=1"));
        }
        var test = tasks.named("test", Test.class);
        var layout = project.getLayout();
        tasks.register(TASK, GuestPackage.class, task -> {
            task.dependsOn(test);
            task.getTestReports().set(test.flatMap(t -> t.getReports().getJunitXml().getOutputLocation()));
            if (nativeImage) {
                var stage = tasks.named("nativeDistribution", NativeDistribution.class);
                task.dependsOn(stage);
                task.getDistribution().set(stage.flatMap(NativeDistribution::getDistribution));
            } else {
                var install = tasks.named("installDist", Sync.class);
                task.dependsOn(install);
                task.getDistribution().set(layout.dir(install.map(Sync::getDestinationDir)));
                var libraries = tasks.named("goldberryStageNativeLibraries", StageNativeLibraries.class).get();
                if (!libraries.getPlan().get().libraries().isEmpty()) {
                    task.dependsOn(libraries);
                    task.getJvmLibraries().set(libraries.getOutputDirectory());
                }
            }
            task.getResult().set(layout.getSettingsDirectory().dir("goldberry-guest-result"));
            task.getExecutable().set(executable);
            task.getSmokeArgs().set(smokeArgs.orElse(List.of()));
        });
    }

    /// Runs the optional smoke check from outside the distribution. Only successful jobs return files.
    @TaskAction
    public void assemble() throws IOException {
        var relative = GuestWorkspace.relative(getExecutable().get());
        var args = getSmokeArgs().get();
        if (args.stream().anyMatch(argument -> !argument.equals(LogRedaction.line(argument)))) {
            throw new GradleException("Remove credentials, signed URLs and controls from goldberry.execution.smokeArgs.");
        }
        ArchiveFiles.publish(getResult().get().getAsFile().toPath(), (temporary, result) -> {
            var distribution = result.resolve("distribution");
            ArchiveFiles.copyTree(getDistribution().get().getAsFile().toPath(), distribution);
            var launcher = distribution.resolve(relative);
            if (!Files.isRegularFile(launcher) || !Files.isExecutable(launcher) || Files.size(launcher) == 0) {
                throw new IOException("Missing or invalid packaged application launcher: " + relative);
            }
            if (getJvmLibraries().isPresent()) {
                installJvmLibraries(distribution, launcher, getJvmLibraries().get().getAsFile().toPath());
            }
            if (!args.isEmpty()) {
                getProcesses().exec(spec -> {
                    spec.workingDir(temporary);
                    spec.executable(launcher);
                    spec.args(args);
                });
            }
            var reports = Files.createDirectory(result.resolve("reports"));
            int count = copyReports(getTestReports().get().getAsFile().toPath(), reports);
            Files.writeString(reports.resolve("build.txt"), "executable=" + relative + "\njunitXmlReports=" + count
                    + "\nsmoke=" + (args.isEmpty() ? "skipped" : "passed") + "\n");
            return "distribution";
        });
    }

    private static void installJvmLibraries(Path distribution, Path launcher, Path libraries) throws IOException {
        var script = Files.readString(launcher).stripTrailing();
        var command = "\nexec \"$JAVACMD\" \"$@\"";
        if (!script.contains("APP_HOME=") || !script.endsWith(command)) {
            throw new IOException("The guest JVM launcher needs Gradle's Unix APP_HOME and Java exec command.");
        }
        ArchiveFiles.copyTree(libraries, Files.createDirectory(distribution.resolve("goldberry-native-libraries")));
        // Expand APP_HOME as one argument after Gradle has parsed the default options with xargs.
        Files.writeString(launcher, script.substring(0, script.length() - command.length())
                + "\nexec \"$JAVACMD\" \"-Dgoldberry.native.root=$APP_HOME/goldberry-native-libraries\" \"$@\"\n");
    }

    private static int copyReports(Path source, Path reports) throws IOException {
        int count = 0;
        if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            try (var files = Files.newDirectoryStream(source, "*.xml")) {
                for (var file : files) {
                    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                        Files.copy(file, Files.createDirectories(reports.resolve("junit")).resolve(file.getFileName()));
                        count++;
                    }
                }
            }
        }
        return count;
    }
}
