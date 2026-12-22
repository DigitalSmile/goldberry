package dev.goldberry.gradle.application.cross;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.jar.JarFile;

import groovy.json.JsonOutput;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.work.DisableCachingByDefault;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.nativeimage.NativeCompile;
import dev.goldberry.gradle.application.packaging.NativeDistribution;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

/// Stages a target executable and records the linked bytes without running the application.
@DisableCachingByDefault(because = "Verify the executable on every build")
public abstract class CrossCompile extends NativeDistribution {
    private static final String X64 = "linux-x64";
    private static final String ARM = "linux-aarch64";
    static final String WINDOWS = "windows-x64";
    static final String MAC = "macos-aarch64";

    @Input
    public abstract Property<Boolean> getForeign();

    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getPreparedInputs();

    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getManifest();

    @OutputFile
    public abstract RegularFileProperty getResult();

    /// Validates every requested direction without resolving application dependencies.
    public static Provider<List<HostTarget>> targets(Project project, Provider<String> host, Provider<List<String>> targets,
            GoldberryWeaveExtension extension) {
        var libraries = extension.getNativeLibraries();
        var directory = project.getLayout().getProjectDirectory();
        var plans = Map.of(X64, libraries.plan(HostTarget.LINUX_X64, directory),
                ARM, libraries.plan(HostTarget.LINUX_AARCH64, directory),
                WINDOWS, libraries.plan(HostTarget.WINDOWS_X64, directory),
                MAC, libraries.plan(HostTarget.MACOS_AARCH64, directory));
        var linkage = extension.getNativeLinkage();
        return host.zip(targets, (local, selected) -> {
            var destinations = selectTargets(local, selected);
            for (var platform : destinations) {
                var target = platform.classifier();
                if (!local.equals(target) && (!"embedded".equals(linkage.get())
                        || !plans.get(local).get().libraries().isEmpty() || !plans.get(target).get().libraries().isEmpty())) {
                    throw new GradleException(local + " → " + target + " cross-compilation requires embedded linkage and no "
                            + "application nativeLibraries.");
                }
            }
            return destinations;
        });
    }

    /// Resolve the target list when Gradle constructs the task graph, after the application DSL.
    public static void register(Project project, Provider<List<HostTarget>> selected) {
        var tasks = project.getTasks();
        var check = tasks.named("goldberryCrossCheck", CrossInputs.class);
        var prepare = tasks.named("goldberryCrossPrepare", CrossInputs.class);
        prepare.configure(task -> task.mustRunAfter(check));
        for (var name : List.of("compileJava", "processResources", "goldberryNativeApplicationJar",
                "goldberryStageNativeResources", "goldberryStageNativeLibraries", "goldberryResolveHostLibraries")) {
            tasks.named(name).configure(task -> task.mustRunAfter(prepare, check));
        }
        for (var name : List.of("goldberryCrossResourceMetadata", "goldberryCrossNativeImage", "goldberryCrossCompile")) {
            tasks.register(name, task -> {
                if (name.equals("goldberryCrossCompile")) {
                    task.setGroup("distribution");
                    task.setDescription("Builds the selected executables with verified GraalVM CE inputs.");
                }
                task.dependsOn((Callable<?>) () -> selected.get().stream().map(id -> name + id.taskSuffix()).toList());
            });
        }
    }

    /// Each target owns a private compiler, executable and distribution.
    public static void registerTarget(Project project, HostTarget platform, Provider<List<HostTarget>> selected,
            Provider<Boolean> foreign, Action<NativeCompile> image,
            BiConsumer<NativeDistribution, TaskProvider<NativeCompile>> stageImage) {
        var tasks = project.getTasks();
        var check = tasks.named("goldberryCrossCheck", CrossInputs.class);
        var prepare = tasks.named("goldberryCrossPrepare", CrossInputs.class);
        var target = platform.classifier();
        var root = prepare.flatMap(task -> task.getDestination().dir(target));
        var manifest = root.map(dir -> dir.file("manifest.json"));
        var compile = tasks.register("goldberryCrossNativeImage" + platform.taskSuffix(), NativeCompile.class, task -> {
            task.dependsOn((Callable<?>) () -> {
                if (!selected.get().contains(platform)) {
                    throw new GradleException("Include " + target + " in -Pgoldberry.targets to build this target.");
                }
                var host = prepare.get().getHost().get();
                if (WINDOWS.equals(host) || (MAC.equals(host) && target.startsWith("linux-"))) {
                    return List.of(check, prepare);
                }
                return prepare;
            });
            // Use the same toolchain selection as the link probe, including in a multi-target build.
            switch (platform) {
                case LINUX_AARCH64 -> task.getLinuxSysroot().set(check.flatMap(CrossInputs::getLinuxArm64Sysroot));
                case LINUX_X64 -> task.getLinuxSysroot().set(check.flatMap(CrossInputs::getLinuxX64Sysroot));
                case WINDOWS_X64 -> {
                    task.dependsOn(check);
                    task.getWindowsCrt().set(check.flatMap(CrossInputs::getWindowsCrt));
                    task.getWindowsSdk().set(check.flatMap(CrossInputs::getWindowsSdk));
                }
            }
            image.execute(task);
            task.getTarget().set(target);
            task.getTarget().disallowChanges();
            task.getCrossAbi().set(foreign.flatMap(cross -> cross ? root.map(dir -> dir.file("abi.zip")) : null));
            task.getCrossAbi().disallowChanges();
            // The external cross linker and sysroot can change behind the same compiler path.
            task.getOutputs().upToDateWhen(candidate -> !((NativeCompile) candidate).getCrossAbi().isPresent());
            task.getGraalvmHome().set(prepare.flatMap(CrossInputs::getHome));
            task.getGraalvmHome().disallowChanges();
            // Adding an unrelated platform to the catalog must not invalidate this image.
            task.getInputs().property("adapter", SignedCatalog.ADAPTER);
            task.getInputs().file(manifest).withPathSensitivity(PathSensitivity.NONE);
        });
        tasks.register("goldberryCrossCompile" + platform.taskSuffix(), CrossCompile.class, task -> {
            stageImage.accept(task, compile);
            task.getTarget().set(target);
            task.getTarget().disallowChanges();
            task.getForeign().set(foreign);
            task.getForeign().disallowChanges();
            task.getPreparedInputs().set(root.map(dir -> dir.file("inputs.json")));
            task.getManifest().set(manifest);
            task.getResult().set(root.map(dir -> dir.file("result.json")));
            task.getDistribution().set(root.map(dir -> dir.dir("distribution")));
            task.getOutputs().upToDateWhen(ignored -> false);
        });
    }

    static List<HostTarget> selectTargets(String host, List<String> targets) {
        var supported = switch (host) {
            case X64 -> Set.of(X64, ARM, WINDOWS, MAC);
            case ARM -> Set.of(X64, WINDOWS, MAC);
            case MAC -> Set.of(ARM, X64, WINDOWS);
            case WINDOWS -> Set.of(X64, ARM, MAC);
            default -> Set.<String>of();
        };
        if (targets.isEmpty() || !supported.containsAll(targets)) {
            throw new GradleException("No local compiler adapter for " + host + " → " + targets
                    + ". Linux x64 supports linux-x64, linux-aarch64, windows-x64 and macos-aarch64."
                    + " Linux ARM64, macOS ARM64 and Windows x64 each support the other three targets."
                    + " Use nativeCompile for a native build on those hosts."
                    + " Use goldberryCrossPrepare for other inputs.");
        }
        return HostTarget.parseTargets(targets);
    }

    /// Checks the JDK 25 view of the embedded classifier jars before launching the foreign builder.
    public static void checkTargetLibraries(String target, Iterable<File> classifiers) throws IOException {
        var directory = "/natives/" + target + "/";
        var library = "dev/goldberry" + directory + switch (target) {
            case WINDOWS -> "goldberry.dll";
            case MAC -> "libgoldberry.dylib";
            default -> "libgoldberry.so";
        };
        boolean core = false;
        for (var file : classifiers) {
            try (var jar = new JarFile(file, true, JarFile.OPEN_READ, Runtime.Version.parse("25"))) {
                var entries = jar.versionedStream().iterator();
                while (entries.hasNext()) {
                    var entry = entries.next();
                    var name = entry.getName();
                    if (!name.startsWith("dev/goldberry/") || !(name.endsWith(".so")
                            || name.endsWith(".dll") || name.endsWith(".dylib"))) {
                        continue;
                    }
                    try (var input = jar.getInputStream(entry)) {
                        if (!name.contains(directory) || !HostChecks.matches(target, input.readNBytes(4096), true)) {
                            throw new IOException("Expected a " + target + " shared library in " + file + " at " + name);
                        }
                    }
                    core |= name.equals(library);
                }
            }
        }
        if (!core) {
            throw new IOException("Missing " + library + " in target classifiers");
        }
    }

    @Override
    protected void stageDistribution() throws IOException {
        var output = getResult().get().getAsFile().toPath();
        Files.deleteIfExists(output);
        var executable = getExecutable().get().getAsFile().toPath();
        var target = getTarget().get();
        checkImage(target, executable);
        var prepared = Toolchain.json(Files.readAllBytes(getPreparedInputs().get().getAsFile().toPath()));
        var result = new LinkedHashMap<String, Object>();
        if (getForeign().get() && target.startsWith("linux-")) {
            var reader = switch (Toolchain.field(prepared, "host")) {
                case WINDOWS -> "llvm-readelf.exe";
                case MAC -> "llvm-readelf";
                default -> "readelf";
            };
            result.putAll(LinuxElf.inspect(target, executable, getTemporaryDir().toPath(), reader));
        }
        super.stageDistribution();
        var linked = getDistribution().get().getAsFile().toPath().resolve(executable.getFileName());
        for (var name : List.of("host", "target", "release", "catalogSha256", "abiSha256")) {
            result.put(name, Toolchain.field(prepared, name));
        }
        var manifest = Files.readAllBytes(getManifest().get().getAsFile().toPath());
        var tool = Toolchain.parse(target, manifest);
        result.put("manifestSha256", Catalog.digest(manifest));
        result.put("java", tool.java());
        result.put("graal", tool.graal());
        result.put("adapter", SignedCatalog.ADAPTER);
        result.put("link", "local");
        result.put("format", switch (target) {
            case WINDOWS -> "PE32+ AMD64";
            case MAC -> "Mach-O arm64";
            case ARM -> "ELF64 AArch64";
            default -> "ELF64 x86-64";
        });
        result.put("status", "linked");
        result.put("executable", linked.getFileName().toString());
        result.put("executableSha256", ArchiveFiles.sha256(linked));
        Files.writeString(output, JsonOutput.toJson(result));
        getLogger().lifecycle("Linked {} executable at {}. No target tests ran.", target, linked);
    }

    static void checkImage(String target, Path executable) throws IOException {
        try (var input = Files.newInputStream(executable)) {
            var header = input.readNBytes(4096);
            // A shared object can carry the same ELF type as a position-independent executable.
            if (!HostChecks.matches(target, header)
                    || target.startsWith("linux-") && ByteBuffer.wrap(header).getLong(24) == 0) {
                throw new IOException("Expected a " + target + " executable at " + executable);
            }
        }
    }
}
