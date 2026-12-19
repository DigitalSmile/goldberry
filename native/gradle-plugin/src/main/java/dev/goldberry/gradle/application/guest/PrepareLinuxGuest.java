package dev.goldberry.gradle.application.guest;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.process.ExecOperations;

import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Selects a prepared disk or asks the verified worker to provision and verify its private image cache.
@UntrackedTask(because = "The worker verifies cached images and their backing files on each use")
public abstract class PrepareLinuxGuest extends GuestEngineTask {
    @Internal
    public abstract Property<GuestPlan> getPlan();

    @Internal
    abstract Property<LinuxBackend> getBackend();

    @Internal
    public abstract DirectoryProperty getRootDirectory();

    @Internal
    public abstract DirectoryProperty getGradleUserHome();

    @Internal
    public abstract DirectoryProperty getImageCache();

    @Internal
    public abstract DirectoryProperty getGraalvmHome();

    @Internal
    public abstract DirectoryProperty getImage();

    @Internal
    public abstract RegularFileProperty getToolsArchive();

    /// Records the selected directory for the build task. The verified disk remains in the private cache.
    @OutputFile
    public abstract RegularFileProperty getPreparedImage();

    @Inject
    protected abstract ExecOperations getExecOperations();

    static String properties(GuestTarget target) {
        return target == GuestTarget.LINUX_ARM64 ? "goldberry.linuxArm64" : "goldberry.linux";
    }

    /// A supplied image bypasses provisioning. Each build verifies the disk again before booting it.
    @TaskAction
    public void prepare() throws IOException {
        getBackend().get().requireHost(getHostClassifier().get(), getPlan().get());
        var target = getPlan().get().profile().target();
        var image = getImage().isPresent() ? getImage().get().getAsFile().toPath() : provision(target);
        if (!Files.isDirectory(image, NOFOLLOW_LINKS)) {
            throw new GradleException("Expected a prepared directory at -P" + properties(target) + ".image=" + image);
        }
        var output = getPreparedImage().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        Files.writeString(output, image.toString(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                NOFOLLOW_LINKS);
        getLogger().lifecycle("{} guest image at {}", target.id(), image);
    }

    private Path provision(GuestTarget target) throws IOException {
        var cache = getImageCache().get().getAsFile().toPath();
        boolean offline = getOffline().get();
        var arm = target == GuestTarget.LINUX_ARM64;
        var base = cache.resolve("ubuntu-26.04-minimal-cloudimg-" + (arm ? "arm64" : "amd64") + ".img");
        var properties = properties(target);
        if (arm && !getToolsArchive().isPresent()) {
            throw new GradleException("Supply the ARM64 tool archive with -P" + properties + ".tools=<tools.tar>.");
        }
        // Older launchers predate the offline environment switch.
        if (offline && !Files.isRegularFile(base, NOFOLLOW_LINKS)) {
            throw new GradleException("Missing cached Ubuntu image in --offline mode. Supply " + base
                    + " or set -P" + properties + ".image=<prepared directory>.");
        }
        Files.createDirectories(cache, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        if (!Files.isDirectory(cache, NOFOLLOW_LINKS) || ((int) Files.getAttribute(cache, "unix:mode") & 0b000_010_010) != 0
                || !Files.getOwner(cache).equals(Files.getOwner(getTemporaryDir().toPath()))) {
            throw new GradleException("Use an owned Linux image cache without group or other write access: " + cache);
        }
        cache = cache.toRealPath();
        var launcher = launcher();
        var tools = getToolsArchive().isPresent()
                ? getToolsArchive().get().getAsFile().toPath()
                : tools(launcher, cache.resolve("tools"));
        requireFile(tools, "Supply a trusted tool archive with -P" + properties + ".tools=<tools.tar>");
        var backend = getBackend().get();
        getLogger().lifecycle("Preparing the {} guest with {} in {}", target.id(), backend.description, cache);
        var command = backend.prefix + "prepare";
        var path = run(Map.of("GOLDBERRY_OFFLINE", Boolean.toString(offline)), launcher, command, cache, tools);
        var image = entry(cache, path);
        requireFile(image.resolve("disk.qcow2"), "Missing provisioned Linux disk");
        return image;
    }

    private Path tools(Path launcher, Path cache) throws IOException {
        var agent = launcher.getParent().resolveSibling("lib/app/agent.jar");
        requireFile(agent, "Use a Linux x64 engine containing the guest agent");
        var properties = getRootDirectory().file("gradle/wrapper/gradle-wrapper.properties").get().getAsFile().toPath();
        requireFile(properties, "Missing project Wrapper properties");
        var home = getGraalvmHome().get().getAsFile().toPath();
        if (!Files.isExecutable(home.resolve("bin/native-image"))) {
            throw new GradleException("Set -Pgoldberry.linux.graalvmHome=<GraalVM Community "
                    + GuestProfile.DEFAULT_GRAALVM + " home> or supply -Pgoldberry.linux.tools=<tools.tar>.");
        }
        var recipe = getTemporaryDir().toPath().resolve("image.sh");
        try (var input = PrepareLinuxGuest.class.getResourceAsStream("image.sh")) {
            if (input == null) {
                throw new GradleException("Missing bundled Linux toolchain recipe image.sh.");
            }
            Files.copy(input, recipe, StandardCopyOption.REPLACE_EXISTING);
        }
        getLogger().lifecycle("Checking the local GraalVM, Ubuntu compiler and cached Wrapper distribution");
        var path = run(Map.of("JAVA_HOME", home.toString(), "GOLDBERRY_WRAPPER_PROPERTIES", properties.toString(),
                "GRADLE_USER_HOME", getGradleUserHome().get().getAsFile().getPath()),
                "/bin/bash", recipe, agent, cache, "--cloud");
        var archive = Path.of(path);
        if (!archive.endsWith("toolchain.tar") || archive.getParent() == null) {
            throw new GradleException("Unexpected Linux toolchain archive path.");
        }
        entry(cache, archive.getParent().toString());
        return archive;
    }

    private String run(Map<String, String> environment, Object... command) {
        var stdout = new ByteArrayOutputStream();
        var result = getExecOperations().exec(spec -> {
            spec.setWorkingDir(getTemporaryDir());
            spec.setEnvironment(Map.of("HOME", getTemporaryDir().getPath(), "PATH", "/usr/bin:/bin", "LC_ALL", "C.UTF-8"));
            spec.environment(environment);
            spec.commandLine(command);
            spec.setStandardOutput(stdout);
            spec.setIgnoreExitValue(true);
        });
        if (result.getExitValue() != 0) {
            throw new GradleException("Linux preparation failed with exit " + result.getExitValue()
                    + ". Check the compiler and image diagnostics above.");
        }
        return stdout.toString(StandardCharsets.UTF_8).stripTrailing();
    }

    static Path entry(Path cache, String output) {
        var path = Path.of(output);
        if (!cache.equals(path.getParent()) || !path.getFileName().toString().matches("[0-9a-f]{64}")
                || !Files.isDirectory(path, NOFOLLOW_LINKS)) {
            throw new GradleException("Expected a verified entry in the Linux image cache " + cache);
        }
        return path;
    }

    private static void requireFile(Path file, String message) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) == 0) {
            throw new GradleException(message + ". Missing or empty file: " + file);
        }
    }
}
