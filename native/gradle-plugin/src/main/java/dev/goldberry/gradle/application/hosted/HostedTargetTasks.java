package dev.goldberry.gradle.application.hosted;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

import dev.goldberry.gradle.application.nativeimage.NativeCompile;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Registers executable and package collection for the selected local and hosted targets.
public final class HostedTargetTasks {
    private HostedTargetTasks() {}

    public static void configure(Project project, GoldberryWeaveExtension extension, Provider<String> host,
            Provider<List<String>> targets, TaskProvider<NativeCompile> nativeCompile) {
        extension.getGithubToken().convention(project.getProviders().environmentVariable("GITHUB_TOKEN"));
        register(project, extension, host, targets, nativeCompile, false);
        register(project, extension, host, targets, nativeCompile, true);
    }

    private static void register(Project project, GoldberryWeaveExtension extension, Provider<String> host,
            Provider<List<String>> targets, TaskProvider<NativeCompile> nativeCompile, boolean packages) {
        var tasks = project.getTasks();
        var layout = project.getLayout();
        var outputs = layout.getBuildDirectory().dir(packages ? "goldberry/packages" : "goldberry/targets");
        var local = targets.zip(host, List::contains);
        var remote = targets.zip(host, (selected, current) -> selected.stream().anyMatch(target -> !target.equals(current)));
        var token = extension.getGithubToken();
        var executable = nativeCompile.flatMap(NativeCompile::getExecutable);

        var prepareName = packages ? "goldberryPreparePackageTargets" : "goldberryPrepareTargetBuild";
        var prepare = tasks.register(prepareName, PrepareTargetBuild.class, task -> {
            task.getTargets().set(targets);
            task.getHost().set(host);
            if (packages) {
                var options = extension.getPackaging();
                task.getWindowsSigning().set(options.getWindows().getSigning());
                var macos = options.getMacos();
                task.getMacosSigning().set(macos.getSigning().orElse(false)
                        .zip(macos.getNotarization().orElse(false), Boolean::logicalOr));
            }
            task.getProjectDirectory().set(layout.getProjectDirectory());
            task.getTargetDirectory().set(outputs);
            task.getRevisionFile().set(layout.getBuildDirectory().file(
                    packages ? "goldberry/package-build/revision" : "goldberry/target-build/revision"));
            task.getTimeout().set(Duration.ofMinutes(1));
        });
        nativeCompile.configure(task -> task.mustRunAfter(prepare));
        tasks.register(packages ? "goldberryPackageTargets" : "goldberryBuildTargets", BuildTargets.class, task -> {
            task.setGroup("distribution");
            task.setDescription(packages ? "Collects verified distributions and installers for the selected targets."
                    : "Builds and collects application executables for the selected targets.");
            task.dependsOn(prepare);
            task.dependsOn((Callable<Object>) () -> {
                if (packages) {
                    return local.get() ? "nativeVerify" : List.of();
                }
                if (!extension.getCompiler().getNativeLinkage().get().equals("embedded")) {
                    throw new GradleException("goldberryBuildTargets requires goldberry.compiler.nativeLinkage = 'embedded'. "
                            + "Use nativeCompile for a local dynamic or static build.");
                }
                if (!extension.getCompiler().getResources().getMode().get().equals("embedded")) {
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
            task.getBuildDirectory().set(layout.getBuildDirectory());
            if (packages) {
                var application = project.getExtensions().getByType(JavaApplication.class);
                task.getApplicationName().set(project.getProviders().provider(application::getApplicationName));
                task.getIdentifier().set(extension.getPackaging().getIdentifier());
                task.getNativeLinkage().set(extension.getCompiler().getNativeLinkage());
                var linux = extension.getPackaging().getLinux();
                task.getSigningKey().set(linux.getSigning().flatMap(sign ->
                        sign ? linux.getSigningKey().orElse("") : null));
            } else {
                task.getLocalExecutable().set(local.flatMap(onHost -> onHost ? executable : null));
            }
            task.getGithubRepository().set(extension.getGithubRepository());
            task.getGithubWorkflow().set(extension.getGithubWorkflow());
            task.getGithubRef().set(extension.getGithubRef());
            task.getGithubToken().set(remote.flatMap(hosted -> hosted ? token : null));
        });
    }
}
