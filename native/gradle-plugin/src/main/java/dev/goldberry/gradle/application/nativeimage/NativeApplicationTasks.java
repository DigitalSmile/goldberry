package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

import org.gradle.api.Action;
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

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.cross.CrossCompile;
import dev.goldberry.gradle.application.packaging.NativeDistribution;
import dev.goldberry.gradle.application.packaging.NativePackageTask;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;
import dev.goldberry.gradle.weave.NativeApplicationJar;
import dev.goldberry.gradle.weave.WeavingTasks;

/// Registers host executable tasks for a modular application.
public final class NativeApplicationTasks {
    private static final String GROUP = "distribution";
    private static final Pattern NATIVE_CLASSIFIER = Pattern.compile(
            "goldberry-(?:natives-.+|(?:html|media|vector)-(?:.+-natives|natives-.+))"
                    + "-(linux-x64|linux-aarch64|macos-aarch64|windows-x64)\\.jar");

    private NativeApplicationTasks() {}

    public static TaskProvider<NativeCompile> configure(Project project, JavaApplication application,
            GoldberryWeaveExtension extension,
            TaskProvider<Jar> jar, FileCollection runtime, FileCollection hostNatives, FileCollection distributionNatives,
            Provider<String> host, Provider<List<String>> targets,
            Provider<List<String>> nativeAccess, Provider<List<String>> launchArguments,
            Provider<Directory> hostLibraries, Provider<Directory> applicationLibraries) {
        var tasks = project.getTasks();
        var layout = project.getLayout();
        var java = project.getExtensions().getByType(JavaPluginExtension.class);
        var toolchains = project.getExtensions().getByType(JavaToolchainService.class);
        extension.getNativeImageArgs().convention(List.of());
        extension.getNativeResources().convention(List.of());
        var resources = extension.getResources();
        resources.getExternal().convention(List.of());
        var placement = resources.getMode().convention("embedded").map(mode -> switch (mode) {
            case "embedded", "external", "hybrid" -> mode;
            default -> throw new GradleException("Set goldberry.resources.mode to 'embedded', 'external' or 'hybrid'.");
        });
        var separate = placement.map(mode -> !mode.equals("embedded"));
        var linkage = extension.getNativeLinkage().convention("embedded").map(mode -> switch (mode) {
            case "embedded", "dynamic", "static" -> mode;
            default -> throw new GradleException("Set goldberry.nativeLinkage to 'embedded', 'dynamic' or 'static'.");
        });
        var home = graalVmHome(project, toolchains, extension);
        var windows = host.map("windows-x64"::equals);

        var woven = tasks.register("goldberryNativeApplicationJar", NativeApplicationJar.class, task -> {
            task.setGroup("build");
            task.setDescription("Stages the application jar with models woven for Native Image.");
            task.getApplicationJar().set(jar.flatMap(Jar::getArchiveFile));
            task.getWeaver().from(project.getConfigurations().named(WeavingTasks.CONFIGURATION));
            task.getCompileClasspath().from(java.getSourceSets().named(SourceSet.MAIN_SOURCE_SET_NAME)
                    .map(SourceSet::getCompileClasspath));
            task.getJavaLauncher().set(toolchains.launcherFor(java.getToolchain()));
            task.getWovenJar().set(layout.getBuildDirectory().file(jar.flatMap(Jar::getArchiveFileName)
                    .map(name -> "goldberry/native-application/" + name)));
        }).flatMap(NativeApplicationJar::getWovenJar);

        var applicationName = project.getProviders().provider(application::getApplicationName);
        var executableName = applicationName.zip(windows, NativeApplicationTasks::executableName);
        var assets = layout.getBuildDirectory().dir("native/nativeCompile/resources");
        var stage = tasks.register("goldberryStageNativeResources", StageNativeResources.class, task -> {
            task.setDescription("Stages selected resources beside the executable and prepares the image inputs.");
            task.getWovenJar().set(separate.flatMap(enabled -> enabled ? woven : null));
            task.getModuleName().set(application.getMainModule());
            task.getNativeResources().set(extension.getNativeResources());
            task.getExternal().set(placement.zip(resources.getExternal(),
                    (mode, globs) -> mode.equals("external") ? List.of("**") : globs));
            task.getImageInputs().set(layout.getBuildDirectory().dir("goldberry/native-resources"));
            task.getResourceDirectory().set(executableName.flatMap(name -> {
                var collision = host.get().startsWith("macos-")
                        ? name.equalsIgnoreCase("resources") : name.equals("resources");
                if (!collision) {
                    return assets;
                }
                if (separate.get()) {
                    throw new GradleException("Change application.applicationName: 'resources' is the external "
                            + "resource directory beside the executable.");
                }
                return null;
            }));
            task.getTarget().set(host);
        });
        var inputs = stage.flatMap(StageNativeResources::getImageInputs);
        var imageJar = separate.flatMap(enabled -> enabled ? inputs.map(dir -> dir.file(StageNativeResources.JAR)) : woven);
        var dependencies = runtime.filter(file -> classifierTarget(file) == null);
        var modulePath = project.files(woven, dependencies);
        var imageModules = project.files(imageJar, dependencies);
        var classifiers = project.files(hostNatives, runtime.filter(file -> host.get().equals(classifierTarget(file))));
        var imageClassifiers = project.files((Callable<Object>) () ->
                linkage.get().equals("embedded") ? classifiers : List.of());
        Action<NativeResourceMetadata> metadata = task -> {
            task.getApplicationJar().set(imageJar);
            task.getExpandGlobs().set(separate);
            task.getModuleName().set(application.getMainModule());
            task.getNativeResources().set(extension.getNativeResources());
        };
        var generate = tasks.register("goldberryNativeResourceMetadata", NativeResourceMetadata.class, task -> {
            metadata.execute(task);
            task.getNativeClassifiers().from(imageClassifiers);
            task.getOutputDirectory().set(layout.getBuildDirectory().dir("goldberry/generated-native-metadata"));
        });
        Action<NativeCompile> image = task -> {
            var output = layout.getBuildDirectory().dir("native/" + task.getName());
            task.dependsOn(stage);
            task.getModulePath().from(imageModules);
            task.getResourceIndex().set(separate.flatMap(enabled ->
                    enabled ? inputs.map(dir -> dir.file(StageNativeResources.INDEX)) : null));
            task.getNativeClassifiers().from(imageClassifiers);
            task.getTarget().set(host);
            task.getDynamicLibraries().set(linkage.flatMap(mode -> mode.equals("dynamic") ? hostLibraries : null));
            task.getStaticLibraries().set(linkage.flatMap(mode -> mode.equals("static") ? hostLibraries : null));
            task.getLibraryOutput().set(output.map(dir -> dir.dir("goldberry-libs")));
            task.getModuleName().set(application.getMainModule());
            task.getMainClass().set(application.getMainClass());
            task.getWindows().set(windows);
            task.getNativeAccessArguments().set(nativeAccess);
            task.getCompilerArguments().set(extension.getNativeImageArgs());
            task.getGeneratedMetadata().set(generate.flatMap(NativeResourceMetadata::getOutputDirectory));
            task.getExplicitMetadata().from(task.getCompilerArguments().map(NativeCompile::metadataPaths));
            task.getGraalvmHome().convention(home);
            task.getGraalvmFiles().from(task.getGraalvmHome().map(directory -> List.of(directory.file("release"),
                    directory.file("bin/native-image"), directory.file("bin/native-image.cmd"),
                    directory.file("bin/native-image.exe"))));
            task.getGraalvmFiles().from(task.getGraalvmHome().zip(linkage, (directory, mode) ->
                    mode.equals("static") ? List.of(directory.file("bin/javac")) : List.of()));
            task.getWorkingDirectory().set(layout.getProjectDirectory());
            task.getExecutable().set(output.zip(executableName, Directory::file));
        };
        BiConsumer<NativeDistribution, TaskProvider<NativeCompile>> stageImage = (task, compiler) -> {
            task.getTarget().set(host);
            task.getExecutable().set(compiler.flatMap(NativeCompile::getExecutable));
            task.getApplicationLibraries().set(applicationLibraries);
            task.getLibraries().set(linkage.flatMap(mode -> mode.equals("dynamic")
                    ? compiler.flatMap(NativeCompile::getLibraryOutput) : null));
            task.getNotices().set(linkage.flatMap(mode -> mode.equals("static")
                    ? hostLibraries.map(dir -> dir.dir("notices")) : null));
            task.getResources().set(separate.flatMap(enabled -> enabled
                    ? stage.flatMap(StageNativeResources::getResourceDirectory) : null));
        };
        var selected = CrossCompile.targets(project, host, targets, extension);
        CrossCompile.register(project, selected);
        for (var platform : HostTarget.values()) {
            var target = platform.classifier();
            var foreign = host.map(local -> !local.equals(target));
            var crossClassifiers = project.files(distributionNatives, runtime)
                    .filter(file -> target.equals(classifierTarget(file)));
            var libraries = foreign.map(cross -> cross ? crossClassifiers : imageClassifiers);
            var crossMetadata = tasks.register("goldberryCrossResourceMetadata" + platform.taskSuffix(),
                    NativeResourceMetadata.class, task -> {
                        metadata.execute(task);
                        task.getNativeClassifiers().from(libraries);
                        task.getOutputDirectory().set(layout.getBuildDirectory().dir("goldberry/generated-cross-metadata/" + target));
                    });
            CrossCompile.registerTarget(project, platform, selected, foreign, task -> {
                image.execute(task);
                // The compiler runs on the host, but the distribution uses the target's filename.
                task.getExecutable().set(layout.getBuildDirectory().dir("native/" + task.getName())
                        .zip(applicationName, (dir, name) -> dir.file(executableName(name, platform == HostTarget.WINDOWS_X64))));
                task.getNativeClassifiers().setFrom(libraries);
                task.getGeneratedMetadata().set(crossMetadata.flatMap(NativeResourceMetadata::getOutputDirectory));
            }, stageImage);
        }
        var compile = tasks.register("nativeCompile", NativeCompile.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Builds the application executable for the current host.");
            image.execute(task);
        });
        var distribution = tasks.register("nativeDistribution", NativeDistribution.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Stages a runnable application directory for the current host.");
            stageImage.accept(task, compile);
            task.getDistribution().set(layout.getBuildDirectory().dir(host.map(target -> "native/nativeDistribution/" + target)));
        });
        extension.getPackaging().getName().convention(applicationName);
        NativePackageTask.register(project, extension.getPackaging(), host, executableName, linkage,
                distribution.flatMap(NativeDistribution::getDistribution));
        tasks.register("nativeRun", NativeRun.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Builds and runs the application executable for the current host.");
            task.getApplicationArguments().convention(List.of());
            var packaged = distribution.flatMap(NativeDistribution::getDistribution).zip(executableName, Directory::file);
            task.getExecutable().set(applicationLibraries.flatMap(ignored -> packaged)
                    .orElse(compile.flatMap(NativeCompile::getExecutable)));
            task.getWorkingDirectory().set(layout.getProjectDirectory());
        });
        var defaults = project.getProviders().provider(application::getApplicationDefaultJvmArgs);
        tasks.register("nativeImageMetadata", NativeImageMetadata.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Traces the woven application with GraalVM's Native Image agent.");
            task.getApplicationArguments().convention(List.of());
            task.dependsOn(modulePath, classifiers);
            task.getInputs().dir(applicationLibraries).optional();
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

    private static String executableName(String name, boolean windows) {
        if (name.isBlank() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")
                || name.contains(":") || (!windows && name.equalsIgnoreCase("goldberry-libs"))) {
            throw new GradleException("Set application.applicationName to a filename outside the reserved goldberry-libs directory.");
        }
        return name + (windows ? ".exe" : "");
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
