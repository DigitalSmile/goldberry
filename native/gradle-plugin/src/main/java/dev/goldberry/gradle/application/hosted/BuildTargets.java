package dev.goldberry.gradle.application.hosted;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;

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

/// Collects the local executable and the verified artifacts from the dispatched workflow run.
@UntrackedTask(because = "The selected revision is built and collected on demand")
public abstract class BuildTargets extends DefaultTask {
    @Internal
    public abstract ListProperty<String> getTargets();

    @Internal
    public abstract Property<String> getHost();

    @Internal
    public abstract DirectoryProperty getProjectDirectory();

    @Internal
    public abstract DirectoryProperty getTargetDirectory();

    @Internal
    public abstract RegularFileProperty getRevisionFile();

    @Internal
    public abstract RegularFileProperty getLocalExecutable();

    @Internal
    public abstract Property<String> getGithubRepository();

    @Internal
    public abstract Property<String> getGithubWorkflow();

    @Internal
    public abstract Property<String> getGithubRef();

    @Internal
    public abstract Property<String> getGithubToken();

    @Inject
    protected abstract ExecOperations getProcesses();

    @TaskAction
    public void collect() throws IOException, InterruptedException {
        var targets = getTargets().get();
        var host = getHost().get();
        var remote = targets.stream().filter(target -> !target.equals(host)).toList();
        var revision = GitRevision.read(getRevisionFile().get().getAsFile().toPath());
        var output = getTargetDirectory().get().getAsFile().toPath();
        var failures = new ArrayList<String>();
        if (targets.contains(host)) {
            try {
                var actual = GitRevision.inspect(getProcesses(), getProjectDirectory().get().getAsFile());
                if (!remote.isEmpty() && !revision.equals(actual)) {
                    throw new IOException("The checkout changed while building " + revision.sha());
                }
                var executable = getLocalExecutable().get().getAsFile().toPath();
                var installed = HostedArtifacts.installLocal(executable, host, revision.sha(),
                        revision.dirty() || !revision.equals(actual), output.resolve(host));
                getLogger().lifecycle("{} built locally at {}", host, installed);
            } catch (IOException | GradleException e) {
                failures.add("Could not collect " + host + ". " + e.getMessage());
            }
        }
        if (!remote.isEmpty()) {
            try {
                var github = new GithubActions(required(getGithubRepository(), "githubRepository"),
                        required(getGithubWorkflow(), "githubWorkflow"), required(getGithubRef(), "githubRef"),
                        required(getGithubToken(), "githubToken or GITHUB_TOKEN"));
                failures.addAll(RemoteBuild.collect(github, remote, revision.sha(), output, getTemporaryDir().toPath(),
                        Duration.ofMinutes(45), Duration.ofSeconds(5), getLogger()::lifecycle));
            } catch (IOException | IllegalArgumentException | GradleException e) {
                failures.add("Could not build hosted targets " + remote + ". " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new GradleException("Goldberry could not collect all requested targets.\n" + String.join("\n", failures));
        }
    }

    private static String required(Property<String> value, String name) {
        var configured = value.getOrNull();
        if (configured == null || configured.isBlank()) {
            throw new GradleException("Set goldberry." + name + " for hosted native builds.");
        }
        return configured;
    }
}
