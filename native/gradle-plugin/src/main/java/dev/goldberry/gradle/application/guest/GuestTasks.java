package dev.goldberry.gradle.application.guest;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Function;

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
        if (providers.gradleProperty("goldberry.guest").isPresent()
                || providers.gradleProperty("goldberry.guestContext").isPresent()) {
            var target = GuestTarget.defaultForHost(host.get()).filter(GuestTasks::linux)
                    .orElseThrow(() -> new GradleException("Expected a Linux Goldberry guest context."));
            var execution = execution(project, extension, target);
            return GuestContext.configure(project, extension, plan.apply(target), execution.buildTask(),
                    execution.executable(), execution.nativeImage());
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
        for (var target : GuestTarget.values()) {
            var selected = plan.apply(target);
            var doctor = tasks.register(DOCTOR + target.taskSuffix(), GuestDoctor.class, task -> {
                task.setGroup("verification");
                task.setDescription("Checks the managed guest plan for " + target.id() + ".");
                task.getHostClassifier().set(host);
                task.getWorkspace().set(root);
                task.getApplicationDirectory().set(directory);
                if (target == GuestTarget.MACOS_ARM64) {
                    task.getMacosImage().set(providers.gradleProperty(MacosImage.PROPERTY));
                }
                task.getPlan().set(selected);
            });
            if (linux(target)) {
                var execution = execution(project, extension, target);
                var backend = providers.gradleProperty(PrepareLinuxGuest.properties(target) + ".accelerator")
                        .orElse("tcg").map(value -> LinuxBackend.select(target, value));
                doctor.configure(task -> {
                    task.getBuildTask().set(execution.buildTask());
                    task.getBackend().set(backend);
                });
                registerLinux(project, extension, target, selected, execution, engine, backend);
            }
        }
        return false;
    }

    private static boolean linux(GuestTarget target) {
        return target == GuestTarget.LINUX_X64 || target == GuestTarget.LINUX_ARM64;
    }

    private record Execution(Provider<GuestExecution> options, Provider<String> buildTask, Provider<String> executable,
            Provider<Boolean> nativeImage) {}

    private static Execution execution(Project project, GoldberryWeaveExtension extension, GuestTarget target) {
        var providers = project.getProviders();
        var common = extension.getExecution();
        var targets = extension.getGuestTargets();
        var options = providers.provider(() -> targets.execution(target));
        var custom = options.flatMap(GuestExecution::getBuildTask).orElse(common.getBuildTask());
        var task = target == GuestTarget.LINUX_X64 ? custom.orElse(GuestPackage.TASK) : custom;
        var nativeImage = providers.gradleProperty("goldberry.guestNative").map(value -> switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new GradleException("Set goldberry.guestNative to true or false.");
        }).orElse(false);
        var app = project.getExtensions().getByType(JavaApplication.class);
        var executable = options.flatMap(GuestExecution::getExecutable).orElse(common.getExecutable())
                .orElse(providers.provider(() -> GuestPackage.TASK.equals(task.getOrNull()) && !nativeImage.get()
                        ? app.getExecutableDir() + "/" + app.getApplicationName() : app.getApplicationName()));
        return new Execution(options, task, executable, nativeImage);
    }

    private static void registerLinux(Project project, GoldberryWeaveExtension extension, GuestTarget target,
            Provider<GuestPlan> plan, Execution execution, Action<GuestEngineTask> engine, Provider<LinuxBackend> backend) {
        var tasks = project.getTasks();
        var providers = project.getProviders();
        var common = extension.getExecution();
        var options = execution.options();
        var gradle = project.getGradle();
        var home = gradle.getGradleUserHomeDir();
        var layout = project.getLayout();
        var root = layout.getSettingsDirectory();
        var properties = PrepareLinuxGuest.properties(target);
        var output = "goldberry/guests/" + target.id();
        var lease = gradle.getSharedServices().registerIfAbsent("goldberryLinuxGuest",
                LinuxGuestBuild.Lease.class, spec -> spec.getMaxParallelUsages().set(1));
        var type = target == GuestTarget.LINUX_X64 ? PrepareLinuxX64.class : PrepareLinuxGuest.class;
        var prepare = tasks.register("goldberryPrepare" + target.taskSuffix(), type, task -> {
            task.setGroup("build");
            task.setDescription("Prepares or reuses a verified " + target.id() + " guest image.");
            engine.execute(task);
            task.getPlan().set(plan);
            task.getBackend().set(backend);
            task.getRootDirectory().set(root);
            task.getGradleUserHome().fileValue(home);
            task.getImageCache().set(root.dir(providers.gradleProperty(properties + ".cache")
                    .orElse(home.toPath().resolve("caches/goldberry/images/" + target.id()).toString())));
            if (target == GuestTarget.LINUX_X64) {
                var java = providers.environmentVariable("GRAALVM_HOME").orElse(providers.systemProperty("java.home"));
                task.getGraalvmHome().set(root.dir(providers.gradleProperty(properties + ".graalvmHome"))
                        .orElse(extension.getGraalvmHome()).orElse(root.dir(java)));
            }
            task.getToolsArchive().set(root.file(providers.gradleProperty(properties + ".tools")));
            task.getImage().set(root.dir(providers.gradleProperty(properties + ".image")));
            task.getPreparedImage().set(layout.getBuildDirectory().file(output + ".image"));
            task.usesService(lease);
        });
        tasks.register("goldberryBuild" + target.taskSuffix(), LinuxGuestBuild.class, task -> {
            task.setGroup("build");
            task.setDescription("Builds and tests the application in a prepared " + target.id() + " guest.");
            engine.execute(task);
            task.getPlan().set(plan);
            task.getBackend().set(backend);
            task.getBuildTask().set(execution.buildTask());
            task.getExecutable().set(execution.executable());
            task.getNativeImage().set(execution.nativeImage());
            task.getSmokeArgs().set(common.getSmokeArgs());
            task.getSmokeArgs().addAll(options.flatMap(GuestExecution::getSmokeArgs).orElse(List.of()));
            task.getApplicationDirectory().set(layout.getProjectDirectory());
            task.getRootDirectory().set(root);
            task.getJobs().set(layout.getBuildDirectory().dir(output));
            task.getWorkspaceInputs().set(common.getWorkspaceInputs());
            task.getWorkspaceInputs().addAll(options.flatMap(GuestExecution::getWorkspaceInputs).orElse(List.of()));
            if (target == GuestTarget.LINUX_X64) {
                var automatic = execution.buildTask().map(GuestPackage.TASK::equals);
                task.getRepository().set(GuestRepository.files(project, plan, automatic));
                task.dependsOn(prepare);
            } else {
                task.dependsOn((Callable<Object>) () -> {
                    task.requireCustomBuild();
                    return prepare;
                });
            }
            task.getImage().set(root.dir(providers.fileContents(prepare.flatMap(PrepareLinuxGuest::getPreparedImage))
                    .getAsText()));
            for (var child : project.getRootProject().getAllprojects()) {
                task.getBuildDirectories().add(child.getLayout().getBuildDirectory().getAsFile());
                task.getProjectDirectories().add(child.getProjectDir());
            }
            task.usesService(lease);
        });
    }

    private static List<GuestTarget> destinations(List<GuestTarget> declared, String classifier) {
        if (!declared.isEmpty()) {
            return declared;
        }
        return List.of(GuestTarget.defaultForHost(classifier).orElseThrow(() -> new GradleException(
                "No default Goldberry guest for this host. Register a target in goldberry { targets { ... } }.")));
    }
}
