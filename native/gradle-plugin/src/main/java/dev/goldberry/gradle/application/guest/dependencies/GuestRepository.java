package dev.goldberry.gradle.application.guest.dependencies;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.provider.Provider;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.weave.WeavingTasks;

/// The selected Maven artifacts and their resolved metadata for an offline Linux x64 guest.
/// The serialized snapshot contains no repository URLs, credentials or Gradle project references.
public record GuestRepository(Map<String, File> artifacts, Map<String, String> descriptors) implements Serializable {
    public GuestRepository {
        artifacts = Map.copyOf(artifacts);
        descriptors = Map.copyOf(descriptors);
    }

    /// Resolves only the automatic guest workflow. A custom task supplies its own workspace dependencies.
    public static Provider<GuestRepository> files(Project project, Provider<GuestPlan> plan, Provider<Boolean> automatic) {
        return project.provider(() -> {
            if (!automatic.get()) {
                return new GuestRepository(Map.of(), Map.of());
            }
            var selection = new Selection();
            var configurations = project.getConfigurations();
            for (var name : List.of("compileClasspath", "testCompileClasspath")) {
                selection.add(configurations.getByName(name), true);
            }
            for (var name : List.of("runtimeClasspath", "testRuntimeClasspath", "goldberryHostNatives",
                    WeavingTasks.CONFIGURATION)) {
                selection.add(configurations.getByName(name), false);
            }
            for (var variant : plan.get().nativePlan().libraries().values()) {
                if (variant.source() instanceof NativeSource.Module module) {
                    var dependency = project.getDependencies().create(module.coordinate());
                    var artifact = configurations.detachedConfiguration(dependency);
                    artifact.setTransitive(false);
                    selection.add(artifact, false);
                }
            }
            return selection.repository();
        });
    }

    /// Writes only regular module files and generated POMs under a fresh, private workspace directory.
    public static void stage(GuestRepository repository, Path directory) throws IOException {
        Files.createDirectory(directory);
        long remaining = 512L << 20;
        for (var artifact : repository.artifacts().entrySet()) {
            var source = artifact.getValue().toPath();
            if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Missing or linked guest dependency: " + artifact.getKey());
            }
            try (var stream = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
                remaining -= ArchiveFiles.copyAtMost(stream, destination(directory, artifact.getKey()), remaining);
                if (stream.read() != -1) {
                    throw new IOException("Guest dependencies exceed 512 MiB.");
                }
            }
        }
        for (var descriptor : repository.descriptors().entrySet()) {
            Files.writeString(destination(directory, descriptor.getKey()), descriptor.getValue(),
                    StandardOpenOption.CREATE_NEW);
        }
    }

    private static Path destination(Path directory, String name) throws IOException {
        for (var part : name.split("/", -1)) {
            ArchiveFiles.checkSegment(part);
        }
        var path = directory.resolve(name);
        Files.createDirectories(path.getParent());
        return path;
    }

    private static final class Selection {
        private final Map<String, File> artifacts = new TreeMap<>();
        private final Map<String, GuestPom> modules = new TreeMap<>();

        void add(Configuration configuration, boolean compile) {
            var incoming = configuration.getIncoming();
            var view = incoming.artifactView(spec -> spec.componentFilter(ModuleComponentIdentifier.class::isInstance));
            for (var artifact : view.getArtifacts().getArtifacts()) {
                var id = (ModuleComponentIdentifier) artifact.getId().getComponentIdentifier();
                var file = artifact.getFile();
                var path = GuestPom.directory(id) + file.getName();
                var previous = artifacts.putIfAbsent(path, file);
                if (previous != null && !file.equals(previous)) {
                    throw new GradleException("Conflicting guest artifacts for " + path);
                }
            }
            for (var component : incoming.getResolutionResult().getAllComponents()) {
                if (component.getId() instanceof ModuleComponentIdentifier id) {
                    var pom = modules.computeIfAbsent(GuestPom.path(id), ignored -> new GuestPom(id));
                    component.getVariants().forEach(pom::variant);
                    for (var edge : component.getDependencies()) {
                        if (edge instanceof ResolvedDependencyResult dependency) {
                            pom.add(dependency, compile);
                        }
                    }
                }
            }
        }

        GuestRepository repository() {
            var descriptors = new TreeMap<String, String>();
            modules.forEach((path, module) -> descriptors.put(path, module.xml()));
            return new GuestRepository(artifacts, descriptors);
        }
    }
}
