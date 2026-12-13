package dev.goldberry.gradle.application.hosted;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

import dev.goldberry.gradle.application.nativeimage.NativeCompile;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Registers executable collection for the selected local and hosted targets.
public final class HostedTargetTasks {
    private HostedTargetTasks() {}

    public static void configure(Project project, GoldberryWeaveExtension extension, Provider<String> host,
            Provider<List<String>> targets, TaskProvider<NativeCompile> nativeCompile) {
        var tasks = project.getTasks();
        var layout = project.getLayout();
        var outputs = layout.getBuildDirectory().dir("goldberry/targets");
        var local = targets.zip(host, List::contains);
        var remote = targets.zip(host, (selected, current) -> selected.stream().anyMatch(target -> !target.equals(current)));
        var token = extension.getGithubToken().convention(project.getProviders().environmentVariable("GITHUB_TOKEN"));
        var executable = nativeCompile.flatMap(NativeCompile::getExecutable);

        var prepare = tasks.register("goldberryPrepareTargetBuild", PrepareTargetBuild.class, task -> {
            task.getTargets().set(targets);
            task.getHost().set(host);
            task.getProjectDirectory().set(layout.getProjectDirectory());
            task.getTargetDirectory().set(outputs);
            task.getRevisionFile().set(layout.getBuildDirectory().file("goldberry/target-build/revision"));
            task.getTimeout().set(Duration.ofMinutes(1));
        });
        nativeCompile.configure(task -> task.mustRunAfter(prepare));
        tasks.register("goldberryBuildTargets", BuildTargets.class, task -> {
            task.setGroup("distribution");
            task.setDescription("Builds and collects application executables for the selected targets.");
            task.dependsOn(prepare);
            task.dependsOn((Callable<Object>) () -> {
                if (!extension.getNativeLinkage().get().equals("embedded")) {
                    throw new GradleException("goldberryBuildTargets requires goldberry.nativeLinkage = 'embedded'. "
                            + "Use nativeCompile for a local dynamic or static build.");
                }
                if (!extension.getResources().getMode().get().equals("embedded")) {
                    throw new GradleException("goldberryBuildTargets collects only the executable. "
                            + "Use nativeCompile for external or hybrid resources.");
                }
                return local.get() ? nativeCompile : List.of();
            });
            task.getTargets().set(targets);
            task.getHost().set(host);
            task.getProjectDirectory().set(layout.getProjectDirectory());
            task.getTargetDirectory().set(outputs);
            task.getRevisionFile().set(prepare.flatMap(PrepareTargetBuild::getRevisionFile));
            task.getLocalExecutable().set(local.flatMap(onHost -> onHost ? executable : null));
            task.getGithubRepository().set(extension.getGithubRepository());
            task.getGithubWorkflow().set(extension.getGithubWorkflow());
            task.getGithubRef().set(extension.getGithubRef());
            task.getGithubToken().set(remote.flatMap(hosted -> hosted ? token : null));
        });
    }
}
