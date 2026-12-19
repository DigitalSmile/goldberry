package dev.goldberry.gradle.application.guest;

import java.nio.file.Path;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.provider.Provider;
import org.gradle.jvm.toolchain.JavaLauncher;

/// Selects the native task owner when the application plugins meet.
/// An explicitly applied GraalVM plugin keeps its binaries, launcher and test options.
/// Ordinary host builds have no dependency on that plugin.
public final class NativeBuildTools {
    static final String ID = "org.graalvm.buildtools.native";
    static final String VERSION = "1.1.21";

    private NativeBuildTools() {}

    /// Wires model weaving into the existing native tasks without realizing them.
    /// Apply Native Build Tools before Goldberry configures the application.
    public static boolean ownsNativeTasks(Project project) {
        var plugin = project.getPlugins().findPlugin(ID);
        if (plugin == null) {
            return false;
        }
        requireVersion(release(plugin.getClass().getClassLoader()));
        var tasks = project.getTasks();
        tasks.named("nativeCompile").configure(task -> task.dependsOn("weaveModels"));
        tasks.named("nativeTestCompile").configure(task -> task.dependsOn("weaveModels", "weaveTestModels"));
        return true;
    }

    // Read the optional plugin's launcher without putting its classes on the application classpath.
    static void checkLauncher(Task task, Path home) {
        if (!task.hasProperty("options") || !(task.property("options") instanceof Provider<?> provider)) {
            throw new GradleException("Expected a Native Build Tools options provider on " + task.getPath() + ".");
        }
        var options = provider.get();
        try {
            var property = (Provider<?>) options.getClass().getMethod("getJavaLauncher").invoke(options);
            if (property.getOrNull() instanceof JavaLauncher launcher
                    && !launcher.getMetadata().getInstallationPath().getAsFile().toPath().equals(home)) {
                throw new GradleException(task.getPath() + " selects " + launcher.getExecutablePath()
                        + " but the managed guest requires the launcher at " + home + ".");
            }
        } catch (ReflectiveOperationException failure) {
            throw new GradleException("Cannot verify the Native Build Tools launcher for " + task.getPath(), failure);
        }
    }

    // The plugin JAR omits Implementation-Version. Read its own release constant
    // from the applied plugin's loader without resolving a buildscript configuration.
    static String release(ClassLoader loader) {
        try {
            var info = Class.forName("org.graalvm.buildtools.VersionInfo", false, loader);
            return String.valueOf(info.getField("NBT_VERSION").get(null));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new GradleException("Cannot identify GraalVM Native Build Tools. Apply " + ID
                    + " version " + VERSION + " before dev.goldberry.application.", failure);
        }
    }

    static void requireVersion(String version) {
        if (!VERSION.equals(version)) {
            throw new GradleException("Found GraalVM Native Build Tools " + version
                    + ". Goldberry has tested " + ID + " version " + VERSION
                    + ". Select that version or remove the plugin to use Goldberry's host tasks.");
        }
    }
}
