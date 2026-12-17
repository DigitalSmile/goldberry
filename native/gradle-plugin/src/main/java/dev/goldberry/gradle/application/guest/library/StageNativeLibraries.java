package dev.goldberry.gradle.application.guest.library;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.guest.dsl.GuestLibraries;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Stages the local runtime files for one target beside their relocatable descriptor.
@DisableCachingByDefault(because = "The inputs are already local files.")
public abstract class StageNativeLibraries extends DefaultTask {
    static final String DESCRIPTOR = "goldberry-native-libraries.tsv";

    @Input
    public abstract Property<DeclaredNativePlan> getPlan();

    @Internal
    public abstract DirectoryProperty getApplicationDirectory();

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
    public static Provider<Directory> register(Project project, GuestLibraries declarations, Provider<String> host) {
        var directory = project.getLayout().getProjectDirectory();
        var local = host.flatMap(classifier -> declarations.plan(Arrays.stream(GuestTarget.values())
                .filter(target -> target.classifier().equals(classifier)).findFirst()
                .orElseThrow(() -> new GradleException("Unsupported native library host: " + classifier)), directory));
        var output = project.getLayout().getBuildDirectory().dir("goldberry/native-libraries");
        var stage = project.getTasks().register("goldberryStageNativeLibraries", StageNativeLibraries.class, task -> {
            task.setGroup("distribution");
            task.setDescription("Stages local runtime libraries and their descriptor for the current platform.");
            task.getApplicationDirectory().set(directory);
            task.getPlan().set(local);
            task.getOutputDirectory().convention(output);
        });
        var staged = stage.flatMap(StageNativeLibraries::getOutputDirectory);
        return local.flatMap(plan -> plan.libraries().isEmpty() ? null : staged);
    }

    @TaskAction
    public void stage() throws IOException {
        stage(getPlan().get(), getApplicationDirectory().get().getAsFile().toPath(),
                getOutputDirectory().get().getAsFile().toPath());
    }

    static void stage(DeclaredNativePlan plan, Path project, Path output) throws IOException {
        var files = new TreeMap<String, Path>();
        var descriptor = new StringBuilder("goldberry-native-libraries\t1\t").append(plan.target().id()).append('\n');
        for (var library : plan.libraries().entrySet()) {
            var variant = library.getValue();
            if (!(variant.source() instanceof NativeSource.Local local)) {
                throw new IOException("Staging '" + library.getKey() + "' requires a local file or directory.");
            }
            var paths = collect(project, local, output);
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
        ArchiveFiles.publish(output, (temporary, result) -> {
            for (var file : files.entrySet()) {
                var destination = result.resolve(file.getKey());
                Files.createDirectories(destination.getParent());
                Files.copy(file.getValue(), destination);
            }
            Files.writeString(result.resolve(DESCRIPTOR), descriptor, StandardOpenOption.CREATE_NEW);
            ArchiveFiles.removeOutput(output);
            return DESCRIPTOR;
        });
    }

    private static Map<String, Path> collect(Path project, NativeSource.Local local, Path output) throws IOException {
        var source = project.resolve(local.path());
        var root = source.toRealPath();
        if (!root.startsWith(project.toRealPath()) || root.startsWith(output) || output.startsWith(root)) {
            throw new IOException("Native source outside the project or overlapping the staging directory: " + source);
        }
        if (Files.isRegularFile(root)) {
            return Map.of(source.getFileName().toString(), root);
        }
        var files = new TreeMap<String, Path>();
        try (var walk = Files.walk(root)) {
            for (var file : walk.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                var relative = root.relativize(file).toString().replace(File.separatorChar, '/');
                NativePaths.relative("runtime path", relative);
                var resolved = file.toRealPath();
                if (!resolved.startsWith(root) || !Files.isRegularFile(resolved)
                        || (Files.isSymbolicLink(file) && Files.readSymbolicLink(file).isAbsolute())) {
                    throw new IOException("Unsafe native library file: " + file);
                }
                // Materialize local aliases by name so the output never links back to the source tree.
                files.put(relative, resolved);
            }
        }
        return files;
    }
}
