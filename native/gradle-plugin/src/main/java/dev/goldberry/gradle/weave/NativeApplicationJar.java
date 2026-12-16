package dev.goldberry.gradle.weave;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ArchiveOperations;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

/// Packages model weaving in a private copy of the application's catalogue-woven jar.
@DisableCachingByDefault(because = "The staged zip entries carry file timestamps")
public abstract class NativeApplicationJar extends DefaultTask {

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getApplicationJar();

    @Classpath
    public abstract ConfigurableFileCollection getWeaver();

    @Classpath
    public abstract ConfigurableFileCollection getCompileClasspath();

    @Nested
    public abstract Property<JavaLauncher> getJavaLauncher();

    @OutputFile
    public abstract RegularFileProperty getWovenJar();

    @Inject
    protected abstract ArchiveOperations getArchives();

    @Inject
    protected abstract FileSystemOperations getFiles();

    @Inject
    protected abstract ExecOperations getProcesses();

    @TaskAction
    public void weave() throws IOException {
        var original = getApplicationJar().get().getAsFile();
        var directory = getTemporaryDir().toPath();
        var classes = directory.resolve("classes");
        getFiles().sync(copy -> {
            copy.from(getArchives().zipTree(original));
            copy.into(classes);
            copy.include("**/*.class");
            copy.exclude("META-INF/**");
        });

        getProcesses().javaexec(process -> {
            process.setExecutable(getJavaLauncher().get().getExecutablePath().getAsFile());
            process.classpath(getWeaver(), classes, getCompileClasspath());
            process.getMainClass().set(WeavingTasks.MAIN_CLASS);
            process.args("--models", classes.toAbsolutePath().toString());
        });

        var staged = directory.resolve("woven.jar");
        Files.copy(original.toPath(), staged, StandardCopyOption.REPLACE_EXISTING);
        try (var archive = FileSystems.newFileSystem(staged); var entries = Files.walk(classes)) {
            for (var file : entries.filter(Files::isRegularFile).toList()) {
                var entry = archive.getPath("/");
                for (var segment : classes.relativize(file)) {
                    entry = entry.resolve(segment.toString());
                }
                Files.copy(file, entry, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        var output = getWovenJar().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        Files.move(staged, output, StandardCopyOption.REPLACE_EXISTING);
    }
}
