package dev.goldberry.gradle.application.guest;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Stream;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.provider.Provider;

import dev.goldberry.gradle.application.guest.dependencies.GuestRepository;
import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Registers application-only guest tasks. Only selected task providers read guest declarations.
public final class GuestTasks {
    private static final String DOCTOR = "goldberryDoctor";

    private GuestTasks() {}

    /// Registers host tasks or validates guest mode. Only the selected guest application may run producers.
    public static boolean configure(Project project, GoldberryWeaveExtension extension, Provider<String> host) {
        var version = extension.getToolchain().getGraalvmVersion().convention(GuestProfile.DEFAULT_GRAALVM);
        var common = extension.getExecution();
        var policy = common.getEmulation().convention(EmulationPolicy.DENY);
        var targets = extension.getGuestTargets();
        var providers = project.getProviders();
        var enabled = providers.provider(targets::declared).zip(host, GuestTasks::destinations);
        var path = project.getPath();
        var directory = project.getLayout().getProjectDirectory();
        var root = project.getLayout().getSettingsDirectory();
        var linux = GuestTarget.LINUX_X64;
        Function<GuestTarget, Provider<GuestPlan>> plan = target -> {
            var libraries = extension.getNativeLibraries().plan(target, directory);
            return providers.provider(() -> {
                if (!enabled.get().contains(target)) {
                    throw new GradleException("Register " + target.id() + " in goldberry { targets { ... } }.");
                }
                var profile = new GuestProfile(target, version.get());
                var options = targets.execution(target);
                var emulation = options == null ? policy : options.getEmulation().orElse(policy);
                return new GuestPlan(GuestPlan.SCHEMA_VERSION, path, profile, emulation.get(), libraries.get());
            });
        };
        var execution = providers.provider(() -> targets.execution(linux));
        var buildTask = execution.flatMap(GuestExecution::getBuildTask).orElse(common.getBuildTask())
                .orElse(GuestPackage.TASK);
        var automatic = buildTask.map(GuestPackage.TASK::equals);
        var nativeImage = providers.gradleProperty("goldberry.guestNative").map(value -> switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new GradleException("Set goldberry.guestNative to true or false.");
        }).orElse(false);
        var smoke = common.getSmokeArgs().zip(execution.flatMap(GuestExecution::getSmokeArgs).orElse(List.of()),
                (base, additional) -> Stream.concat(base.stream(), additional.stream()).toList());
        var app = project.getExtensions().getByType(JavaApplication.class);
        var executable = execution.flatMap(GuestExecution::getExecutable).orElse(common.getExecutable())
                .orElse(providers.provider(() -> automatic.get() && !nativeImage.get()
                        ? app.getExecutableDir() + "/" + app.getApplicationName() : app.getApplicationName()));
        if (providers.gradleProperty("goldberry.guest").isPresent()
                || providers.gradleProperty("goldberry.guestContext").isPresent()) {
            return GuestContext.configure(project, extension, plan.apply(linux), buildTask, executable,
                    nativeImage, host.get());
        }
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

        Action<GuestEngineTask> engine = task -> {
            task.getHostClassifier().set(host);
            var gradle = project.getGradle();
            task.getCache().fileValue(gradle.getGradleUserHomeDir().toPath()
                    .resolve("caches/goldberry/guest-engines").toFile());
            task.getOffline().set(gradle.getStartParameter().isOffline());
            task.getArchive().set(directory.file(providers.gradleProperty("goldberry.guestEngine.archive")));
            task.getSha256().set(providers.gradleProperty("goldberry.guestEngine.sha256"));
        };
        tasks.register("goldberryResolveGuestEngine", ResolveGuestEngine.class, task -> {
            task.setGroup("distribution");
            task.setDescription("Installs and verifies the managed guest engine for the current host.");
            engine.execute(task);
        });
        var linuxPlan = plan.apply(linux);
        var gradle = project.getGradle();
        var home = gradle.getGradleUserHomeDir();
        var layout = project.getLayout();
        var lease = gradle.getSharedServices().registerIfAbsent("goldberryLinuxGuest",
                LinuxGuestBuild.Lease.class, spec -> spec.getMaxParallelUsages().set(1));
        var prepare = tasks.register("goldberryPrepareLinuxX64", PrepareLinuxX64.class, task -> {
            task.setGroup("build");
            task.setDescription("Prepares or reuses a verified Linux x64 guest image.");
            engine.execute(task);
            task.getPlan().set(linuxPlan);
            task.getRootDirectory().set(root);
            task.getGradleUserHome().fileValue(home);
            task.getImageCache().set(root.dir(providers.gradleProperty("goldberry.linux.cache")
                    .orElse(home.toPath().resolve("caches/goldberry/images/linux-x64").toString())));
            task.getGraalvmHome().set(root.dir(providers.gradleProperty("goldberry.linux.graalvmHome"))
                    .orElse(extension.getGraalvmHome())
                    .orElse(root.dir(providers.environmentVariable("GRAALVM_HOME").orElse(providers.systemProperty("java.home")))));
            task.getToolsArchive().set(root.file(providers.gradleProperty("goldberry.linux.tools")));
            task.getImage().set(root.dir(providers.gradleProperty("goldberry.linux.image")));
            task.getPreparedImage().set(layout.getBuildDirectory().file("goldberry/guests/linux-x64.image"));
            task.usesService(lease);
        });
        tasks.register("goldberryBuildLinuxX64", LinuxGuestBuild.class, task -> {
            task.setGroup("build");
            task.setDescription("Builds and tests the application in a prepared Linux x64 guest.");
            engine.execute(task);
            task.getPlan().set(linuxPlan);
            task.getBuildTask().set(buildTask);
            task.getExecutable().set(executable);
            task.getNativeImage().set(nativeImage);
            task.getSmokeArgs().set(smoke);
            task.getRepository().set(GuestRepository.files(project, linuxPlan, automatic));
            task.getApplicationDirectory().set(directory);
            task.getRootDirectory().set(root);
            task.getJobs().set(project.getLayout().getBuildDirectory().dir("goldberry/guests/linux-x64"));
            task.getWorkspaceInputs().set(common.getWorkspaceInputs());
            task.getWorkspaceInputs().addAll(execution.flatMap(GuestExecution::getWorkspaceInputs).orElse(List.of()));
            task.dependsOn(prepare);
            task.getImage().set(root.dir(providers.fileContents(prepare.flatMap(PrepareLinuxX64::getPreparedImage))
                    .getAsText()));
            for (var child : project.getRootProject().getAllprojects()) {
                task.getBuildDirectories().add(child.getLayout().getBuildDirectory().getAsFile());
                task.getProjectDirectories().add(child.getProjectDir());
            }
            task.usesService(lease);
        });
        for (var target : GuestTarget.values()) {
            tasks.register(DOCTOR + target.taskSuffix(), GuestDoctor.class, task -> {
                task.setGroup("verification");
                task.setDescription("Checks the managed guest plan for " + target.id() + ".");
                task.getHostClassifier().set(host);
                task.getWorkspace().set(root);
                task.getApplicationDirectory().set(directory);
                if (target == linux) {
                    task.getBuildTask().set(buildTask);
                }
                if (target == GuestTarget.MACOS_ARM64) {
                    task.getMacosImage().set(providers.gradleProperty(MacosImage.PROPERTY));
                }
                task.getPlan().set(plan.apply(target));
            });
        }
        return false;
    }

    private static List<GuestTarget> destinations(List<GuestTarget> declared, String classifier) {
        if (!declared.isEmpty()) {
            return declared;
        }
        return List.of(GuestTarget.defaultForHost(classifier).orElseThrow(() -> new GradleException(
                "No default Goldberry guest for this host. Register a target in goldberry { targets { ... } }.")));
    }
}
