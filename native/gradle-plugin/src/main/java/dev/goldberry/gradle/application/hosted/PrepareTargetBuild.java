package dev.goldberry.gradle.application.hosted;

import java.io.IOException;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.archive.ArchiveFiles;

/// Clears selected results and records the revision that the builders will use.
@UntrackedTask(because = "Each target build starts with fresh destinations and a fresh Git revision")
public abstract class PrepareTargetBuild extends DefaultTask {
    @Internal
    public abstract ListProperty<String> getTargets();

    @Internal
    public abstract Property<Boolean> getWindowsSigning();

    @Internal
    public abstract Property<Boolean> getMacosSigning();

    @Internal
    public abstract Property<String> getHost();

    @Internal
    public abstract DirectoryProperty getProjectDirectory();

    @Internal
    public abstract DirectoryProperty getTargetDirectory();

    @Internal
    public abstract RegularFileProperty getRevisionFile();

    @Inject
    protected abstract ExecOperations getProcesses();

    @TaskAction
    public void prepare() throws IOException {
        var targets = getTargets().get();
        var output = getTargetDirectory().get().getAsFile().toPath();
        for (var target : targets) {
            ArchiveFiles.removeOutput(output.resolve(target));
        }
        var host = getHost().get();
        var local = targets.contains(host);
        var remote = targets.stream().filter(target -> !target.equals(host)).toList();
        if ((remote.contains("windows-x64") && getWindowsSigning().getOrElse(false))
                || (remote.contains("macos-aarch64") && getMacosSigning().getOrElse(false))) {
            throw new GradleException("Hosted MSI and DMG collection supports unsigned packages only. "
                    + "Run nativeVerify on the signing host for signed or notarized packages.");
        }
        var revision = GitRevision.inspect(getProcesses(), getProjectDirectory().get().getAsFile());
        if (!remote.isEmpty()) {
            if (revision.sha() == null) {
                throw new GradleException("Hosted targets require a Git checkout with a pushed commit.");
            }
            if (revision.dirty() && local) {
                throw new GradleException("A mixed local and hosted build requires a clean Git working tree for "
                        + revision.sha() + ".");
            }
            if (revision.dirty()) {
                getLogger().warn("Hosted targets use {}. Uncommitted changes in this checkout are omitted.", revision.sha());
            }
            getLogger().lifecycle("GitHub Actions targets {} at {}", remote, revision.sha());
        }
        if (local) {
            getLogger().lifecycle("Local target {} at {}", host,
                    revision.sha() == null ? "the project sources" : revision.sha());
        }
        revision.write(getRevisionFile().get().getAsFile().toPath());
    }
}
