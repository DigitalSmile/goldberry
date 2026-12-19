package dev.goldberry.gradle.application.guest.library;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.dsl.GuestLibraries;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Stages runtime files for one target beside their relocatable descriptor.
@DisableCachingByDefault(because = "Staging only gathers the selected runtime files.")
public abstract class StageNativeLibraries extends DefaultTask {
    static final String DESCRIPTOR = "goldberry-native-libraries.tsv";

    @Input
    public abstract Property<DeclaredNativePlan> getPlan();

    /// Applies the guest target's runtime checks before publishing the libraries.
    @Input
    public abstract Property<Boolean> getManagedGuest();

    @Internal
    public abstract DirectoryProperty getApplicationDirectory();

    @Internal
    public abstract DirectoryProperty getWorkspace();

    /// Track each resolved artifact or producer separately, including the producing task dependency.
    @Nested
    public abstract MapProperty<String, SourceRoot> getResolvedSources();

    /// One classifier artifact or a guest producer's declared output.
    public record SourceRoot(FileCollection files) {
        /// A second declared output can be absent from Gradle's file snapshot.
        @Input
        public int getRootCount() {
            return files.getFiles().size();
        }

        @InputFiles
        @PathSensitive(PathSensitivity.RELATIVE)
        public FileCollection getFiles() {
            return files;
        }
    }

    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public List<File> getLocalSources() {
        var project = getApplicationDirectory().get();
        return getPlan().get().libraries().values().stream().map(NativeVariant::source)
                .filter(NativeSource.Local.class::isInstance).map(NativeSource.Local.class::cast)
                .map(local -> project.file(local.path()).getAsFile()).toList();
    }

    /// Returns an absent directory for projects without applicable host libraries.
    public static Provider<Directory> register(Project project, GuestLibraries declarations, Provider<String> host,
            boolean managedGuest) {
        var directory = project.getLayout().getProjectDirectory();
        var local = host.flatMap(classifier -> declarations.plan(Arrays.stream(GuestTarget.values())
                .filter(target -> target.classifier().equals(classifier)).findFirst()
                .orElseThrow(() -> new GradleException("Unsupported native library host: " + classifier)), directory));
        var output = project.getLayout().getBuildDirectory().dir("goldberry/native-libraries");
        var stage = project.getTasks().register("goldberryStageNativeLibraries", StageNativeLibraries.class, task -> {
            task.setGroup("distribution");
            task.setDescription("Stages runtime libraries and their descriptor for the current platform.");
            task.getApplicationDirectory().set(directory);
            task.getWorkspace().set(project.getLayout().getSettingsDirectory());
            task.getPlan().set(local);
            task.getManagedGuest().set(managedGuest);
            task.getResolvedSources().set(project.provider(() -> sources(project, local.get(), managedGuest)));
            task.getOutputDirectory().convention(output);
        });
        var staged = stage.flatMap(StageNativeLibraries::getOutputDirectory);
        return local.flatMap(plan -> plan.libraries().isEmpty() ? null : staged);
    }

    private static Map<String, SourceRoot> sources(Project project, DeclaredNativePlan plan, boolean managedGuest) {
        var sources = new TreeMap<String, SourceRoot>();
        plan.libraries().forEach((name, variant) -> {
            if (variant.source() instanceof NativeSource.Module module) {
                var dependency = project.getDependencies().create(module.coordinate());
                var artifact = project.getConfigurations().detachedConfiguration(dependency);
                artifact.setTransitive(false);
                sources.put(name, new SourceRoot(artifact));
            } else if (variant.source() instanceof NativeSource.GuestTask guest) {
                if (!managedGuest) {
                    throw new GradleException("Native library '" + name + "' requires a managed guest build. "
                            + "Cannot run " + guest.taskPath() + " on the host.");
                }
                var producer = project.getTasks().getByPath(guest.taskPath());
                sources.put(name, new SourceRoot(producer.getOutputs().getFiles()));
            }
        });
        return sources;
    }

    @TaskAction
    public void stage() throws IOException {
        var resolved = new TreeMap<String, Path>();
        for (var entry : getResolvedSources().get().entrySet()) {
            var source = entry.getValue();
            if (source.getRootCount() != 1) {
                throw new GradleException("Native library '" + entry.getKey()
                        + "' requires exactly one declared output file or directory.");
            }
            resolved.put(entry.getKey(), source.files().getSingleFile().toPath());
        }
        stage(getPlan().get(), getApplicationDirectory().get().getAsFile().toPath(),
                getOutputDirectory().get().getAsFile().toPath(), getWorkspace().get().getAsFile().toPath(), resolved,
                getManagedGuest().get());
    }

    static void stage(DeclaredNativePlan plan, Path project, Path output, Path workspace, Map<String, Path> resolved,
            boolean managedGuest) throws IOException {
        ArchiveFiles.publish(output, (temporary, result) -> {
            var inputs = new NativeInputs(project, output, workspace, temporary);
            var files = new TreeMap<String, Path>();
            var descriptor = new StringBuilder("goldberry-native-libraries\t1\t").append(plan.target().id()).append('\n');
            for (var library : plan.libraries().entrySet()) {
                var variant = library.getValue();
                var paths = inputs.collect(variant.source(), resolved.get(library.getKey()));
                var entry = variant.entryFile();
                if (!paths.containsKey(entry) || Files.size(paths.get(entry)) == 0) {
                    throw new IOException("Missing or empty native entry '" + entry + "' for " + library.getKey());
                }
                descriptor.append(library.getKey()).append('\t').append(entry);
                for (var file : paths.entrySet()) {
                    var name = file.getKey();
                    if (name.equals(DESCRIPTOR) || files.putIfAbsent(name, file.getValue()) != null) {
                        throw new IOException("Conflicting native runtime path: " + name);
                    }
                    if (!name.equals(entry)) {
                        descriptor.append('\t').append(name);
                    }
                }
                descriptor.append('\n');
            }
            for (var file : files.entrySet()) {
                var destination = result.resolve(file.getKey());
                Files.createDirectories(destination.getParent());
                Files.copy(file.getValue(), destination);
            }
            if (managedGuest && (plan.target() == GuestTarget.LINUX_X64 || plan.target() == GuestTarget.LINUX_ARM64)) {
                LinuxRuntime.checkLibraries(result, plan);
            }
            Files.writeString(result.resolve(DESCRIPTOR), descriptor, StandardOpenOption.CREATE_NEW);
            ArchiveFiles.removeOutput(output);
            return DESCRIPTOR;
        });
    }
}
