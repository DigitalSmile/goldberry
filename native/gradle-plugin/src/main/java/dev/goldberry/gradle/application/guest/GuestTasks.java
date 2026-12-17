package dev.goldberry.gradle.application.guest;

import java.util.List;
import java.util.concurrent.Callable;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Registers application-only guest tasks. Only selected task providers read guest declarations.
public final class GuestTasks {
    private static final String DOCTOR = "goldberryDoctor";

    private GuestTasks() {}

    /// Wires the matrix without resolving any of the application's configurations.
    public static void configure(Project project, GoldberryWeaveExtension extension, Provider<String> host) {
        var version = extension.getToolchain().getGraalvmVersion().convention(GuestProfile.DEFAULT_GRAALVM);
        var policy = extension.getExecution().getEmulation().convention(EmulationPolicy.DENY);
        var targets = extension.getGuestTargets();
        var providers = project.getProviders();
        var enabled = providers.provider(targets::declared).zip(host, GuestTasks::destinations);
        var tasks = project.getTasks();
        tasks.register(DOCTOR, GuestMatrix.class, task -> {
            task.setGroup("verification");
            task.setDescription("Checks the managed guest plan for the selected targets.");
            task.getEnabledTargets().set(enabled);
            var all = task.getEnabledTargets();
            var selected = all.zip(task.getTargetFilter(), GuestMatrix::select).orElse(all);
            // Resolve task names after command-line options are applied. A property provider
            // alone contributes its producers, which are empty for these option values.
            task.dependsOn((Callable<List<String>>) () -> selected.get().stream()
                    .map(target -> DOCTOR + target.taskSuffix()).toList());
        });

        var path = project.getPath();
        var directory = project.getLayout().getProjectDirectory();
        var root = project.getLayout().getSettingsDirectory();
        tasks.register("goldberryResolveGuestEngine", ResolveGuestEngine.class, task -> {
            task.setGroup("distribution");
            task.setDescription("Installs and verifies the managed guest engine for the current host.");
            task.getHostClassifier().set(host);
            var gradle = project.getGradle();
            task.getCache().fileValue(gradle.getGradleUserHomeDir().toPath()
                    .resolve("caches/goldberry/guest-engines").toFile());
            task.getOffline().set(gradle.getStartParameter().isOffline());
            task.getArchive().set(directory.file(providers.gradleProperty("goldberry.guestEngine.archive")));
            task.getSha256().set(providers.gradleProperty("goldberry.guestEngine.sha256"));
        });
        for (var target : GuestTarget.values()) {
            tasks.register(DOCTOR + target.taskSuffix(), GuestDoctor.class, task -> {
                task.setGroup("verification");
                task.setDescription("Checks the managed guest plan for " + target.id() + ".");
                task.getHostClassifier().set(host);
                task.getWorkspace().set(root);
                task.getApplicationDirectory().set(directory);
                if (target == GuestTarget.MACOS_ARM64) {
                    task.getMacosImage().set(providers.gradleProperty(MacosImage.PROPERTY));
                }
                var libraries = extension.getNativeLibraries().plan(target, directory);
                task.getPlan().set(providers.provider(() -> {
                    if (!enabled.get().contains(target)) {
                        throw new GradleException("Register " + target.id() + " in goldberry { targets { ... } }.");
                    }
                    var profile = new GuestProfile(target, version.get());
                    return new GuestPlan(GuestPlan.SCHEMA_VERSION, path, profile,
                            targets.emulation(target, policy).get(), libraries.get());
                }));
            });
        }
    }

    private static List<GuestTarget> destinations(List<GuestTarget> declared, String classifier) {
        if (!declared.isEmpty()) {
            return declared;
        }
        return List.of(GuestTarget.defaultForHost(classifier).orElseThrow(() -> new GradleException(
                "No default Goldberry guest for this host. Register a target in goldberry { targets { ... } }.")));
    }
}
