package dev.goldberry.gradle.application;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.ResolvableDependencies;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.artifacts.result.UnresolvedDependencyResult;
import org.gradle.api.distribution.DistributionContainer;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.api.tasks.testing.Test;
import org.gradle.build.event.BuildEventsListenerRegistry;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.util.GradleVersion;

import dev.goldberry.gradle.GoldberryPluginVersion;
import dev.goldberry.gradle.application.archive.ResolveNativeLibraries;
import dev.goldberry.gradle.application.hosted.HostedTargetTasks;
import dev.goldberry.gradle.application.library.StageNativeLibraries;
import dev.goldberry.gradle.application.nativeimage.NativeApplicationTasks;
import dev.goldberry.gradle.application.nativeimage.NativeBuildTools;
import dev.goldberry.gradle.application.progress.NativeBuildReport;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;
import dev.goldberry.gradle.weave.WeavingTasks;

/// Configures Goldberry weaving and extends Gradle's modular application launch.
/// Requires Gradle 9.1.0 or later running on JDK 25 or later.
/// Projects that also apply Gradle's `application` plugin get the matching BOM,
/// native libraries for local launches and the selected distribution targets.
///
/// Read more: [Installing Goldberry with Gradle](https://goldberry.dev/docs/getting-started/installing.html#gradle).
public final class GoldberryApplicationPlugin implements Plugin<Project> {
    private final BuildEventsListenerRegistry events;

    @Inject
    public GoldberryApplicationPlugin(BuildEventsListenerRegistry events) {
        this.events = events;
    }

    @Override
    public void apply(Project project) {
        if (GradleVersion.current().compareTo(GradleVersion.version("9.1.0")) < 0) {
            throw new GradleException("dev.goldberry.application requires Gradle 9.1.0 or newer running on JDK 25 or newer.");
        }
        WeavingTasks.configure(project);
        var java = project.getExtensions().getByType(JavaPluginExtension.class);
        java.getToolchain().getLanguageVersion().convention(JavaLanguageVersion.of(25));
        var extension = project.getExtensions().getByType(GoldberryWeaveExtension.class);
        var type = extension.getCompiler().getType().convention("graalvm");
        project.afterEvaluate(ignored -> {
            type.finalizeValue();
            if (!type.get().equals("graalvm")) {
                throw new GradleException("Unsupported goldberry.compiler.type '" + type.get() + "'. Use 'graalvm'.");
            }
        });
        project.getPluginManager().withPlugin("application", ignored -> configureApplication(project, extension));
    }

    private void configureApplication(Project project, GoldberryWeaveExtension extension) {
        var version = GoldberryPluginVersion.current();

        var dependencies = project.getDependencies();
        dependencies.add(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME,
                dependencies.platform("dev.goldberry:goldberry-bom:" + version));
        var properties = project.getProviders();
        var host = properties.systemProperty("os.name").zip(properties.systemProperty("os.arch"), HostTarget::detect);
        var configurations = project.getConfigurations();
        for (var name : List.of(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME,
                JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME)) {
            configurations.named(name).configure(configuration ->
                    configuration.getIncoming().afterResolve(incoming -> checkGoldberryVersions(incoming, version)));
        }
        var runtime = configurations.getByName(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME);
        // Keep this graph free of plugin-selected classifiers: distributions can resolve without the host's jars.
        var libraries = runtime.getIncoming().getResolutionResult().getRootComponent().map(NativeLibraries::from);
        var hostNatives = nativeClassifiers(project, "goldberryHostNatives", host.map(List::of), libraries, version);
        var hostClassifier = host.map(HostTarget::classifier);
        var local = StageNativeLibraries.register(project, extension.getNativeLibraries(), host);
        var rootArgument = local.map(dir -> List.of("-Dgoldberry.native.root=" + dir.getAsFile().getAbsolutePath()))
                .orElse(List.of());
        var launchArguments = host.zip(libraries, (target, selected) -> {
            var arguments = new ArrayList<>(selected.nativeAccessArguments());
            arguments.addAll(target.platformArguments());
            return arguments;
        }).zip(rootArgument, (arguments, root) -> {
            arguments.addAll(root);
            return List.copyOf(arguments);
        });
        project.getTasks().named("run", JavaExec.class).configure(task -> {
            task.classpath(hostNatives);
            task.getInputs().dir(local).optional();
            task.getJvmArgumentProviders().add(launchArguments::get);
        });
        project.getTasks().named("test", Test.class).configure(task -> {
            task.getInputs().dir(local).optional();
            task.getJvmArgumentProviders().add(rootArgument::get);
        });
        configurations.named(JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME).configure(configuration ->
                configuration.extendsFrom(hostNatives));

        var configuredTargets = extension.getCompiler().getTargets().convention(hostClassifier.map(List::of));
        var distributionTargets = properties.gradleProperty("goldberry.targets")
                .map(value -> List.of(value.split(",", -1)))
                .orElse(configuredTargets).map(HostTarget::parseTargets);
        var distributionNatives = nativeClassifiers(project, "goldberryDistributionNatives", distributionTargets,
                libraries, version);
        project.getExtensions().getByType(DistributionContainer.class).named("main").configure(distribution ->
                distribution.getContents().into("lib", copy -> copy.from(distributionNatives.minus(runtime))));
        var jar = project.getTasks().named(JavaPlugin.JAR_TASK_NAME, Jar.class);
        var distributionClasspath = project.files(jar.flatMap(Jar::getArchiveFile), runtime, distributionNatives);
        var application = project.getExtensions().getByType(JavaApplication.class);
        PortableStartScripts.configure(project, application, distributionClasspath,
                libraries.map(NativeLibraries::nativeAccessArguments));
        var classifiers = distributionTargets.map(targets -> targets.stream().map(HostTarget::classifier).toList());
        if (NativeBuildTools.ownsNativeTasks(project)) {
            // Host packaging and collection consume Goldberry's typed compiler outputs.
            return;
        }
        var target = classifiers.map(selected -> {
            if (selected.size() != 1) {
                throw new GradleException("Select one native archive target with -Pgoldberry.targets=<target>.");
            }
            return selected.get(0);
        });
        var html = properties.provider(() -> runtime.getAllDependencies().withType(ExternalModuleDependency.class)
                .stream().filter(dependency -> "dev.goldberry".equals(dependency.getGroup())
                        && dependency.getName().equals("goldberry-html"))
                .flatMap(dependency -> dependency.getArtifacts().stream())
                .map(artifact -> artifact.getClassifier()).toList());
        ResolveNativeLibraries.register(project, target, archiveModules(runtime, target, html), version, false);
        var hostLibraries = ResolveNativeLibraries.register(project, hostClassifier,
                archiveModules(runtime, hostClassifier, html), version, true);
        var nativeCompile = NativeApplicationTasks.configure(project, application, extension, jar, runtime, hostNatives,
                hostClassifier, libraries.map(NativeLibraries::nativeAccessArguments),
                launchArguments, hostLibraries, local);
        HostedTargetTasks.configure(project, extension, hostClassifier, classifiers, nativeCompile);
        NativeBuildReport.register(project, events, hostClassifier, classifiers);
    }

    private static Provider<List<String>> archiveModules(Configuration runtime, Provider<String> target,
            Provider<List<String>> html) {
        var liteHtml = target.zip(html, (destination, declared) -> declared.contains("natives-" + destination));
        return runtime.getIncoming().getResolutionResult().getRootComponent().zip(liteHtml, NativeLibraries::archiveModules);
    }

    private static Configuration nativeClassifiers(Project project, String name, Provider<List<HostTarget>> targets,
            Provider<NativeLibraries> libraries, String version) {
        var dependencies = project.getDependencies();
        return project.getConfigurations().create(name, configuration -> {
            configuration.setCanBeConsumed(false);
            configuration.getDependencies().addAllLater(targets.zip(libraries, (destinations, selected) -> {
                var classifiers = new ArrayList<Dependency>();
                for (var coordinate : selected.coordinates(destinations, version)) {
                    var dependency = (ExternalModuleDependency) dependencies.create(coordinate);
                    dependency.setTransitive(false);
                    classifiers.add(dependency);
                }
                return classifiers;
            }));
        });
    }

    private static void checkGoldberryVersions(ResolvableDependencies incoming, String version) {
        for (var dependency : incoming.getResolutionResult().getAllDependencies()) {
            if (dependency instanceof ResolvedDependencyResult resolved
                    && resolved.getSelected().getId() instanceof ModuleComponentIdentifier selected) {
                requireVersion(selected.getGroup(), selected.getModule(), selected.getVersion(), version);
            } else if (dependency instanceof UnresolvedDependencyResult unresolved
                    && unresolved.getAttempted() instanceof ModuleComponentSelector attempted) {
                requireVersion(attempted.getGroup(), attempted.getModule(), attempted.getVersion(), version);
            }
        }
    }

    private static void requireVersion(String group, String module, String actual, String expected) {
        if (group.equals("dev.goldberry") && (module.equals("goldberry") || module.startsWith("goldberry-"))
                && !actual.isEmpty() && !actual.equals(expected)) {
            throw new GradleException("Goldberry dependency " + group + ":" + module + ":" + actual
                    + " does not match the application plugin release " + expected);
        }
    }
}
