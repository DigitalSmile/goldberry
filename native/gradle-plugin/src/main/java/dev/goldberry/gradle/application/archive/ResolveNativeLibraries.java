package dev.goldberry.gradle.application.archive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;

import dev.goldberry.gradle.application.progress.BuildProgress;
import dev.goldberry.gradle.application.progress.ReportingTask;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Verifies a local or downloaded release archive and stages the application's native modules.
@CacheableTask
public abstract class ResolveNativeLibraries extends DefaultTask implements ReportingTask {

    /// Registers independent output trees for host compilation and explicit archive verification.
    public static Provider<Directory> register(Project project, Provider<String> target, Provider<List<String>> modules,
            String version, boolean host) {
        var layout = project.getLayout();
        var properties = project.getProviders();
        var gradle = project.getGradle();
        var cache = gradle.getGradleUserHomeDir().toPath().resolve("caches/goldberry/native-archives");
        var offline = gradle.getStartParameter().isOffline();
        var taskName = host ? "goldberryResolveHostLibraries" : "goldberryResolveNativeLibraries";
        var path = host ? "goldberry/host-libraries/" : "goldberry/native-libraries/";
        return project.getTasks().register(taskName, ResolveNativeLibraries.class, task -> {
            if (host) {
                var mode = project.getExtensions().getByType(GoldberryWeaveExtension.class).getCompiler().getNativeLinkage();
                task.getLinkage().set(target.zip(mode, (id, linkage) -> {
                    if (id.equals("windows-x64") && linkage.equals("static")) {
                        throw new GradleException("Static Goldberry linkage on windows-x64 needs MSVC-compatible "
                                + "archives. Set goldberry.compiler.nativeLinkage to 'embedded' or 'dynamic'.");
                    }
                    return linkage;
                }));
                task.getLinkage().disallowChanges();
            } else {
                task.setGroup("distribution");
                task.getLinkage().convention("");
            }
            task.setDescription("Verifies and stages a Goldberry native archive for one target.");
            task.getArchiveCache().fileValue(cache.toFile());
            task.getOffline().set(offline);
            task.getTarget().set(target);
            task.getModules().set(modules);
            task.getToolkitVersion().set(version);
            var linkage = task.getLinkage().map(value -> {
                if (!value.equals("static") && !value.equals("dynamic")) {
                    throw new GradleException("Select --linkage=static or --linkage=dynamic for the native archive.");
                }
                return value;
            });
            var name = target.zip(linkage, (id, mode) -> new NativeArchive(version, id, mode).name());
            var directory = layout.getProjectDirectory();
            task.getArchive().set(directory.dir(properties.gradleProperty("goldberry.nativeArchives"))
                    .zip(name, (root, file) -> root.file(file)));
            task.getChecksums().set(directory.file(properties.gradleProperty("goldberry.nativeChecksums")));
            task.getOutputDirectory().set(layout.getBuildDirectory().dir(target.zip(linkage,
                    (id, mode) -> path + id + "/" + mode)));
            task.getLogsRoot().set(layout.getBuildDirectory().dir("goldberry/logs"));
        }).flatMap(ResolveNativeLibraries::getOutputDirectory);
    }

    /// The version supplied by the application plugin.
    @Input
    public abstract Property<String> getToolkitVersion();

    /// The single distribution target selected for this invocation.
    @Input
    public abstract Property<String> getTarget();

    /// The archive variant to verify independently of Native Image.
    @Input
    @Option(option = "linkage", description = "Native archive variant (static or dynamic).")
    public abstract Property<String> getLinkage();

    /// Core and the application's selected optional modules.
    @Input
    public abstract ListProperty<String> getModules();

    /// Explicit local ZIP. When absent, a numbered plugin resolves the matching GitHub Release asset.
    @InputFiles
    @Optional
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getArchive();

    /// Distinguishes a missing local input from an intentional release lookup.
    @Input
    public boolean isLocalArchive() {
        return getArchive().isPresent();
    }

    /// The Gradle user home's cache of verified release ZIPs.
    @Internal
    public abstract DirectoryProperty getArchiveCache();

    /// Whether Gradle forbids network transfers for this invocation.
    @Internal
    public abstract Property<Boolean> getOffline();

    /// Independently supplied SHA-256 pins for release assets.
    @InputFiles
    @Optional
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getChecksums();

    /// Verified files for this target and variant.
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /// Log location when the resolver is registered independently of the application plugin.
    @Internal
    public abstract DirectoryProperty getLogsRoot();

    /// Stages only verified files. A failed attempt leaves no partial result.
    @TaskAction
    public void resolve() {
        var target = getTarget().get();
        var variant = new NativeArchive(getToolkitVersion().get(), target, getLinkage().get());
        var name = variant.name();
        try (var progress = getBuildReport().isPresent() ? start(target, BuildProgress.Step.RESOLVE)
                : new BuildProgress(getLogsRoot().get().getAsFile().toPath(), target, getPath(), getLogger())) {
            if (getChecksums().isPresent() && !getChecksums().get().getAsFile().isFile()) {
                throw new GradleException("For " + name + " set -Pgoldberry.nativeChecksums=<trusted SHA256SUMS file>.");
            }
            var output = getOutputDirectory().get().getAsFile().toPath();
            var archive = isLocalArchive() ? getArchive().get().getAsFile().toPath() : null;
            var checksums = getChecksums().isPresent() ? getChecksums().get().getAsFile().toPath() : null;
            if (archive != null && !Files.isRegularFile(archive)) {
                throw new GradleException("Missing " + name + " in -Pgoldberry.nativeArchives.");
            }
            if ((archive != null && inside(archive, output)) || (checksums != null && inside(checksums, output))) {
                throw new GradleException("Keep native archives and checksums outside the task output directory.");
            }
            ArchiveFiles.removeOutput(output);
            var releases = new ReleaseArchives(getArchiveCache().get().getAsFile().toPath(), getOffline().get());
            variant.install(archive, releases, checksums, getModules().get(), output, progress);
            progress.success();
        } catch (IOException failure) {
            throw new GradleException("Cannot resolve " + name + ". " + failure.getMessage(), failure);
        }
    }

    private static boolean inside(Path input, Path output) throws IOException {
        return input.normalize().startsWith(output.normalize())
                || (Files.exists(output) && input.toRealPath().startsWith(output.toRealPath()));
    }
}
