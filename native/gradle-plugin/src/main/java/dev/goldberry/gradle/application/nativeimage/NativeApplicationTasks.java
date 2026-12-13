package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaToolchainService;

import dev.goldberry.gradle.weave.GoldberryWeaveExtension;
import dev.goldberry.gradle.weave.NativeApplicationJar;
import dev.goldberry.gradle.weave.WeavePlugin;

/// Registers host executable tasks for a modular application.
public final class NativeApplicationTasks {
    private static final String GROUP = "distribution";
    private static final Pattern NATIVE_CLASSIFIER = Pattern.compile(
            "goldberry-(?:natives-.+|(?:html|media|vector)-(?:.+-natives|natives-.+))"
                    + "-(linux-x64|linux-aarch64|macos-aarch64|windows-x64)\\.jar");

    private NativeApplicationTasks() {}

    public static TaskProvider<NativeCompile> configure(Project project, JavaApplication application,
            GoldberryWeaveExtension extension,
            TaskProvider<Jar> jar, FileCollection runtime, FileCollection hostNatives, Provider<String> host,
            Provider<List<String>> nativeAccess, Provider<List<String>> launchArguments,
            Provider<Directory> hostLibraries) {
        var tasks = project.getTasks();
        var layout = project.getLayout();
        var java = project.getExtensions().getByType(JavaPluginExtension.class);
        var toolchains = project.getExtensions().getByType(JavaToolchainService.class);
        extension.getNativeImageArgs().convention(List.of());
        extension.getNativeResources().convention(List.of());
        var dynamic = extension.getNativeLinkage().convention("embedded").map(linkage -> switch (linkage) {
            case "embedded" -> false;
            case "dynamic" -> true;
            default -> throw new GradleException("Set goldberry.nativeLinkage to 'embedded' or 'dynamic'.");
        });
        var home = graalVmHome(project, toolchains, extension);
        var windows = host.map("windows-x64"::equals);

        var woven = tasks.register("goldberryNativeApplicationJar", NativeApplicationJar.class, task -> {
            task.setGroup("build");
            task.setDescription("Stages the application jar with models woven for Native Image.");
            task.getApplicationJar().set(jar.flatMap(Jar::getArchiveFile));
            task.getWeaver().from(project.getConfigurations().named(WeavePlugin.CONFIGURATION));
            task.getCompileClasspath().from(java.getSourceSets().named(SourceSet.MAIN_SOURCE_SET_NAME)
                    .map(SourceSet::getCompileClasspath));
            task.getJavaLauncher().set(toolchains.launcherFor(java.getToolchain()));
            task.getWovenJar().set(layout.getBuildDirectory().file(jar.flatMap(Jar::getArchiveFileName)
                    .map(name -> "goldberry/native-application/" + name)));
        }).flatMap(NativeApplicationJar::getWovenJar);

        var modulePath = project.files(woven, runtime.filter(file -> classifierTarget(file) == null));
        var classifiers = project.files(hostNatives, runtime.filter(file -> host.get().equals(classifierTarget(file))));
        var imageClassifiers = project.files((Callable<Object>) () -> dynamic.get() ? List.of() : classifiers);
        var generate = tasks.register("goldberryNativeResourceMetadata", NativeResourceMetadata.class, task -> {
            task.getApplicationJar().set(woven);
            task.getNativeClassifiers().from(imageClassifiers);
            task.getModuleName().set(application.getMainModule());
            task.getNativeResources().set(extension.getNativeResources());
            task.getOutputDirectory().set(layout.getBuildDirectory().dir("goldberry/generated-native-metadata"));
        });
        var applicationName = project.getProviders().provider(application::getApplicationName);
        var compile = tasks.register("nativeCompile", NativeCompile.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Builds the application executable for the current host.");
            task.getModulePath().from(modulePath);
            task.getNativeClassifiers().from(imageClassifiers);
            task.getDynamicLibraries().set(dynamic.flatMap(enabled -> enabled ? hostLibraries : null));
            task.getLibraryOutput().set(layout.getBuildDirectory().dir("native/nativeCompile/goldberry-libs"));
            task.getModuleName().set(application.getMainModule());
            task.getMainClass().set(application.getMainClass());
            task.getWindows().set(windows);
            task.getNativeAccessArguments().set(nativeAccess);
            task.getCompilerArguments().set(extension.getNativeImageArgs());
            task.getGeneratedMetadata().set(generate.flatMap(NativeResourceMetadata::getOutputDirectory));
            task.getExplicitMetadata().from(task.getCompilerArguments().map(NativeCompile::metadataPaths));
            task.getGraalvmHome().set(home);
            task.getGraalvmFiles().from(home.map(directory -> List.of(directory.file("release"),
                    directory.file("bin/native-image"), directory.file("bin/native-image.cmd"),
                    directory.file("bin/native-image.exe"))));
            task.getWorkingDirectory().set(layout.getProjectDirectory());
            task.getExecutable().set(layout.getBuildDirectory().file(applicationName.zip(windows, (name, onWindows) ->
                    "native/nativeCompile/" + name + (onWindows ? ".exe" : ""))));
        });
        tasks.register("nativeRun", NativeRun.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Builds and runs the application executable for the current host.");
            task.getApplicationArguments().convention(List.of());
            task.getExecutable().set(compile.flatMap(NativeCompile::getExecutable));
            task.getWorkingDirectory().set(layout.getProjectDirectory());
        });
        var defaults = project.getProviders().provider(application::getApplicationDefaultJvmArgs);
        tasks.register("nativeImageMetadata", NativeImageMetadata.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Traces the woven application with GraalVM's Native Image agent.");
            task.getApplicationArguments().convention(List.of());
            task.dependsOn(modulePath, classifiers);
            task.getModulePath().from(modulePath);
            task.getNativeClassifiers().from(classifiers);
            task.getModuleName().set(application.getMainModule());
            task.getMainClass().set(application.getMainClass());
            task.getWindows().set(windows);
            task.getJvmArguments().set(defaults.zip(launchArguments, (provided, required) -> {
                var arguments = new ArrayList<String>();
                provided.forEach(arguments::add);
                required.stream().filter(argument -> !arguments.contains(argument)).forEach(arguments::add);
                return arguments;
            }));
            task.getGraalvmHome().set(home);
            task.getWorkingDirectory().set(layout.getProjectDirectory());
            task.getOutputDirectory().set(layout.getBuildDirectory().dir("goldberry/native-metadata"));
        });
        return compile;
    }

    static String classifierTarget(File file) {
        var match = NATIVE_CLASSIFIER.matcher(file.getName());
        return match.matches() ? match.group(1) : null;
    }

    private static Provider<Directory> graalVmHome(Project project, JavaToolchainService toolchains,
            GoldberryWeaveExtension extension) {
        var providers = project.getProviders();
        var environment = project.getLayout().dir(providers.environmentVariable("GRAALVM_HOME").map(File::new));
        // Gradle 9 marks the Native Image capability incubating. A vendor filter would miss compatible JDKs.
        @SuppressWarnings("UnstableApiUsage")
        var detected = toolchains.launcherFor(spec -> {
            spec.getLanguageVersion().set(JavaLanguageVersion.of(25));
            spec.getNativeImageCapable().set(true);
        });
        return extension.getGraalvmHome().orElse(environment).orElse(providers.provider(() -> {
            try {
                return detected.get().getMetadata().getInstallationPath();
            } catch (RuntimeException e) {
                throw new GradleException("No GraalVM for JDK 25 found. Set goldberry.graalvmHome or GRAALVM_HOME.", e);
            }
        }));
    }
}
