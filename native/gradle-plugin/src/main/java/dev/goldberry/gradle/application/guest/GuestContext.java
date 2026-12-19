package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.compile.JavaCompile;

import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;
import dev.goldberry.gradle.application.progress.LogRedaction;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Binds a single offline Wrapper invocation to the application and native inputs selected by the host.
final class GuestContext {
    static final String FILE = "goldberry-guest.properties";
    private static final Path JDK = Path.of("/jdk");

    private GuestContext() {}

    static String task(String project, String name) {
        var path = (project.equals(":") ? "" : project) + ":" + name;
        if (path.length() > 1024 || name.contains(":") || !path.matches("(?::[A-Za-z0-9_][A-Za-z0-9_.-]*+)++")
                || name.equals("goldberryBuildLinuxX64") || name.equals("goldberryPrepareLinuxX64")
                || name.equals("goldberryBuildLinuxArm64") || name.equals("goldberryPrepareLinuxArm64")
                || name.equals("goldberryResolveGuestEngine")) {
            throw new GradleException("Set goldberry.execution.buildTask to a local application task name.");
        }
        return path;
    }

    static Properties request(GuestPlan plan, String job, String task, String executable, boolean nativeImage,
            List<String> smoke) {
        var properties = new Properties();
        properties.setProperty("schema", "1");
        properties.setProperty("job", job);
        properties.setProperty("target", plan.profile().target().id());
        properties.setProperty("graalvm", plan.profile().graalvmVersion());
        properties.setProperty("executable", executable);
        properties.setProperty("emulation", plan.emulation().name());
        properties.setProperty("jdk", JDK.toString());
        properties.setProperty("project", plan.applicationProject());
        properties.setProperty("task", task);
        if (task.endsWith(":" + GuestPackage.TASK)) {
            if (plan.profile().target() != GuestTarget.LINUX_X64) {
                throw new GradleException("Automatic guest packaging requires Linux x64. Set goldberry.execution.buildTask.");
            }
            properties.setProperty("distribution", nativeImage ? "native" : "jvm");
            for (int i = 0; i < smoke.size(); i++) {
                var argument = smoke.get(i);
                if (!argument.equals(LogRedaction.line(argument))) {
                    throw new GradleException("Remove credentials, signed URLs and controls from goldberry.execution.smokeArgs.");
                }
                properties.setProperty("smoke." + i, argument);
            }
        }
        properties.setProperty("workspace", ".");
        properties.setProperty("result", "goldberry-guest-result");
        plan.nativePlan().libraries().forEach((name, variant) -> {
            var prefix = "library." + name + ".";
            properties.setProperty(prefix + "entry", variant.entryFile());
            var source = variant.source();
            if (source instanceof NativeSource.Local local) {
                properties.setProperty(prefix + "path", local.path());
            } else if (source instanceof NativeSource.Module module) {
                properties.setProperty(prefix + "module", module.coordinate());
                selection(properties, prefix, module.includes(), module.stripPrefix());
            } else if (source instanceof NativeSource.GuestTask producer) {
                properties.setProperty(prefix + "task", producer.taskPath());
                selection(properties, prefix, producer.includes(), producer.stripPrefix());
            }
        });
        return properties;
    }

    private static void selection(Properties properties, String prefix, List<String> includes, String stripPrefix) {
        properties.setProperty(prefix + "stripPrefix", stripPrefix);
        for (int i = 0; i < includes.size(); i++) {
            properties.setProperty(prefix + "include." + i, includes.get(i));
        }
    }

    static void write(Path root, Properties request) throws IOException {
        try (var out = Files.newOutputStream(root.resolve(FILE), StandardOpenOption.CREATE_NEW)) {
            request.store(out, null);
        }
    }

    static boolean configure(Project project, GoldberryWeaveExtension extension,
            Provider<GuestPlan> plan, Provider<String> buildTask, Provider<String> executable,
            Provider<Boolean> nativeImage) {
        var providers = project.getProviders();
        var job = providers.gradleProperty("goldberry.job").getOrElse("");
        var file = providers.gradleProperty("goldberry.guestContext").getOrElse("");
        if (!providers.gradleProperty("goldberry.guest").getOrElse("").equals("true")) {
            throw new GradleException("Missing Goldberry guest marker.");
        }
        // The two fixed worker probes predate project dispatch and cannot use guest producers.
        if (file.isEmpty() && job.equals("linux-probe")) {
            return false;
        }
        if (!file.equals(FILE) || !job.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new GradleException("Expected a Linux Goldberry guest context and job ID.");
        }
        var path = project.getLayout().getSettingsDirectory().file(FILE).getAsFile().toPath();
        var context = new Properties();
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            context.load(input);
            verifyLauncher(Path.of(System.getProperty("java.home")));
        } catch (IOException failure) {
            throw new GradleException("Cannot validate the Goldberry guest context. " + failure.getMessage(), failure);
        }
        var application = context.getProperty("project", "");
        var selected = context.getProperty("task", "");
        if (application.isBlank() || !selected.equals(task(application, selected.substring(selected.lastIndexOf(':') + 1)))
                || !project.getGradle().getStartParameter().getTaskNames().equals(List.of(selected))) {
            throw new GradleException("The guest request does not match the selected application task.");
        }
        if (!project.getPath().equals(application)) {
            return false;
        }
        // Only the host saw the user's command-line properties when selecting smoke arguments.
        var smoke = new ArrayList<String>();
        while (context.containsKey("smoke." + smoke.size())) {
            smoke.add(context.getProperty("smoke." + smoke.size()));
        }
        extension.getGraalvmHome().convention(project.getLayout().dir(project.provider(JDK::toFile)));
        project.afterEvaluate(app -> {
            var name = buildTask.getOrElse("");
            var task = task(app.getPath(), name);
            if (!context.equals(request(plan.get(), job, task, executable.get(), nativeImage.get(), smoke))
                    || !extension.getGraalvmHome().get().getAsFile().toPath().equals(JDK)) {
                throw new GradleException("The application, task, launcher or native plan differs from the guest request.");
            }
            if (name.equals(GuestPackage.TASK)) {
                GuestPackage.register(app, nativeImage.get(), app.provider(() -> List.copyOf(smoke)), executable);
            } else {
                app.getTasks().named(name);
            }
        });
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> compile.doFirst(action -> {
            var compiler = ((JavaCompile) action).getJavaCompiler().get().getMetadata();
            if (!compiler.getInstallationPath().getAsFile().toPath().equals(JDK)) {
                throw new GradleException("The selected Java compiler conflicts with the managed guest JDK at " + JDK);
            }
        }));
        project.getPluginManager().withPlugin(NativeBuildTools.ID, ignored -> {
            for (var name : List.of("nativeCompile", "nativeTestCompile")) {
                project.getTasks().named(name).configure(task ->
                        task.doFirst(action -> NativeBuildTools.checkLauncher(action, JDK)));
            }
        });
        return true;
    }

    private static void verifyLauncher(Path home) throws IOException {
        if (!home.equals(JDK) || !Files.isExecutable(home.resolve("bin/native-image"))
                || !Files.readAllLines(home.resolve("release")).contains(
                        "GRAALVM_VERSION=\"" + GuestProfile.DEFAULT_GRAALVM + "\"")) {
            throw new IOException("Expected managed GraalVM " + GuestProfile.DEFAULT_GRAALVM + " at " + JDK);
        }
    }
}
