package dev.goldberry.gradle.application.guest.dsl;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.inject.Inject;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.library.NativeVariant;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// One target's primary runtime library and the source of its supporting files.
public abstract class GuestVariant {
    private final List<Function<Directory, NativeSource>> sources = new ArrayList<>();

    @Inject
    protected abstract ObjectFactory getObjects();

    /// Primary library path after any prefix removal.
    public abstract Property<String> getEntryFile();

    /// Uses a project-relative file or directory.
    public void from(String path) {
        sources.add(ignored -> new NativeSource.Local(path));
    }

    /// Uses a Gradle file or directory under this project.
    public void from(FileSystemLocation location) {
        from(location.getAsFile());
    }

    /// Uses a local file or directory under this project.
    public void from(File path) {
        sources.add(directory -> {
            var root = directory.getAsFile().toPath();
            var local = root.resolve(path.toPath()).normalize();
            if (!local.startsWith(root)) {
                throw new IllegalArgumentException("Local library source must be inside the declaring project.");
            }
            return new NativeSource.Local(root.relativize(local).toString().replace(File.separatorChar, '/'));
        });
    }

    /// Selects the contents of a ZIP or JAR classifier, or a single file by basename.
    public void fromModule(String coordinate) {
        fromModule(coordinate, ignored -> {});
    }

    /// Selects files from one classifier artifact in the project's repositories.
    /// Resolution is non-transitive and runs where the application is built.
    public void fromModule(String coordinate, Action<? super Selection> configure) {
        var selection = getObjects().newInstance(Selection.class);
        configure.execute(selection);
        sources.add(ignored -> new NativeSource.Module(coordinate, selection.getIncludes().get(),
                selection.getStripPrefix().getOrElse("")));
    }

    /// Selects the single declared output file or directory of a task inside a managed guest.
    public void fromGuestTask(String taskPath) {
        fromGuestTask(taskPath, ignored -> {});
    }

    /// Selects files under one declared guest output. The path is an absolute Gradle task path.
    /// The host never schedules this producer.
    public void fromGuestTask(String taskPath, Action<? super Selection> configure) {
        var selection = getObjects().newInstance(Selection.class);
        configure.execute(selection);
        sources.add(ignored -> new NativeSource.GuestTask(taskPath, selection.getIncludes().get(),
                selection.getStripPrefix().getOrElse("")));
    }

    NativeVariant snapshot(String name, GuestTarget target, Directory projectDirectory) {
        var context = "Native variant for '" + name + "' on " + target.id();
        if (sources.size() != 1) {
            throw new GradleException(context + " requires exactly one source (from, fromModule or fromGuestTask).");
        }
        var entry = getEntryFile().getOrNull();
        if (entry == null) {
            throw new GradleException(context + " requires entryFile.");
        }
        try {
            return new NativeVariant(sources.get(0).apply(projectDirectory), entry);
        } catch (IllegalArgumentException failure) {
            throw new GradleException(context + " is invalid. " + failure.getMessage(), failure);
        }
    }

    /// Paths relative to the archive or the producer's single output root.
    public interface Selection {
        /// Case-sensitive Ant patterns relative to the root. An empty list selects every file.
        ListProperty<String> getIncludes();

        /// Adds include patterns before prefix removal.
        default void include(String... patterns) {
            getIncludes().addAll(patterns);
        }

        /// Optional directory prefix that every selected file must have. Staging removes it.
        Property<String> getStripPrefix();

        /// Sets the prefix to remove.
        default void stripPrefix(String prefix) {
            getStripPrefix().set(prefix);
        }
    }
}
