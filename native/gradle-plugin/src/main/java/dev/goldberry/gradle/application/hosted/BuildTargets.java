package dev.goldberry.gradle.application.hosted;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;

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

import dev.goldberry.gradle.application.packaging.OpenPgp;
import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.ReportingTask;

/// Collects the local build and verified artifacts from the dispatched workflow run.
@UntrackedTask(because = "The selected revision is built and collected on demand")
public abstract class BuildTargets extends DefaultTask implements ReportingTask {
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
    public abstract DirectoryProperty getBuildDirectory();

    @Internal
    public abstract Property<String> getApplicationName();

    @Internal
    public abstract Property<String> getIdentifier();

    @Internal
    public abstract Property<String> getNativeLinkage();

    @Internal
    public abstract Property<String> getSigningKey();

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
        var packages = new HashMap<String, HostedPackage>();
        if (getApplicationName().isPresent()) {
            var identifier = required(getIdentifier(), "packaging.identifier");
            for (var target : targets) {
                packages.put(target, new HostedPackage(target, getApplicationName().get(), identifier,
                        getNativeLinkage().get(), target.startsWith("linux-") ? signatureCheck() : null));
            }
        }
        var failures = new ArrayList<String>();
        if (targets.contains(host)) {
            try (var progress = start(host, BuildProgress.Step.COLLECT)) {
                var actual = GitRevision.inspect(getProcesses(), getProjectDirectory().get().getAsFile());
                if (!remote.isEmpty() && !revision.equals(actual)) {
                    throw new IOException("The checkout changed while building " + revision.sha());
                }
                var source = packages.isEmpty() ? getLocalExecutable().get().getAsFile().toPath()
                        : getBuildDirectory().get().getAsFile().toPath().resolve("native");
                var installed = HostedArtifacts.installLocal(source, host, revision.sha(),
                        revision.dirty() || !revision.equals(actual), output.resolve(host), packages.get(host));
                try (var smoke = progress.child(BuildProgress.Step.SMOKE)) {
                    smoke.skipped();
                }
                progress.artifact(installed);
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
                        Duration.ofMinutes(45), Duration.ofSeconds(5), getLogger()::lifecycle, packages,
                        target -> start(target, BuildProgress.Step.COLLECT)));
            } catch (IOException | IllegalArgumentException | GradleException e) {
                failures.add("Could not build hosted targets " + remote + ". " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new GradleException("Goldberry could not collect all requested targets.\n" + String.join("\n", failures));
        }
    }

    private HostedPackage.SignatureCheck signatureCheck() {
        if (!getSigningKey().isPresent()) {
            return null;
        }
        var key = new OpenPgp(required(getSigningKey(), "packaging.linux.signingKey"));
        return (deb, signature) -> key.verify(deb, signature, getProcesses());
    }

    private static String required(Property<String> value, String name) {
        var configured = value.getOrNull();
        if (configured == null || configured.isBlank()) {
            throw new GradleException("Set goldberry." + name + " for target collection.");
        }
        return configured;
    }
}
