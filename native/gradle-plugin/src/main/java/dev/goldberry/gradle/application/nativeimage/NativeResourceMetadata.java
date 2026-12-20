package dev.goldberry.gradle.application.nativeimage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

import groovy.json.JsonOutput;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/// Registers application and target classifier resources for the native executable.
@CacheableTask
public abstract class NativeResourceMetadata extends DefaultTask {

    /// The packaged application and its resources.
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getApplicationJar();

    /// The name of the module containing the resources.
    @Input
    public abstract Property<String> getModuleName();

    /// Additional GraalVM resource globs supplied by the application.
    @Input
    public abstract ListProperty<String> getNativeResources();

    /// Enumerate retained entries when a glob could also select external files.
    @Input
    public abstract Property<Boolean> getExpandGlobs();

    /// The target classifier jars on the image compiler's classpath.
    @Classpath
    public abstract ConfigurableFileCollection getNativeClassifiers();

    /// The directory passed to Native Image as an additional metadata input.
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /// Writes the generated reachability metadata.
    @TaskAction
    public void generate() throws IOException {
        var json = metadata(getApplicationJar().get().getAsFile(), getModuleName().get(),
                getNativeResources().get(), getNativeClassifiers().getFiles(), getExpandGlobs().get());
        var output = Files.createDirectories(getOutputDirectory().get().getAsFile().toPath());
        Files.writeString(output.resolve("reachability-metadata.json"), json);
    }

    static String metadata(File applicationJar, String module, List<String> extraGlobs,
            Collection<File> nativeClassifiers) throws IOException {
        return metadata(applicationJar, module, extraGlobs, nativeClassifiers, false);
    }

    private static String metadata(File applicationJar, String module, List<String> extraGlobs,
            Collection<File> nativeClassifiers, boolean expand) throws IOException {
        var selected = fileEntries(applicationJar).stream()
                .filter(expand ? ResourcePlacement.selected(extraGlobs)
                        : name -> name.endsWith(".kdl") || name.endsWith(".css"))
                .map(NativeResourceMetadata::exactGlob);
        var moduleResources = (expand ? selected : Stream.concat(selected, extraGlobs.stream()))
                .distinct()
                .sorted()
                .map(glob -> new TreeMap<>(Map.of("module", module, "glob", glob)))
                .toList();
        var resources = new ArrayList<Map<String, String>>(moduleResources);
        var nativeGlobs = new TreeSet<String>();
        for (var classifier : nativeClassifiers) {
            fileEntries(classifier).stream()
                    .filter(name -> name.startsWith("dev/goldberry/"))
                    .map(NativeResourceMetadata::exactGlob)
                    .forEach(nativeGlobs::add);
        }
        nativeGlobs.forEach(glob -> resources.add(Map.of("glob", glob)));
        return JsonOutput.prettyPrint(JsonOutput.toJson(Map.of("resources", resources))) + "\n";
    }

    private static List<String> fileEntries(File archive) throws IOException {
        try (var jar = new JarFile(archive)) {
            return jar.stream()
                    .filter(entry -> !entry.isDirectory())
                    .map(ZipEntry::getName)
                    .toList();
        }
    }

    private static String exactGlob(String name) {
        return name.replaceAll("([*?\\[\\]{}])", "\\\\$1");
    }
}
