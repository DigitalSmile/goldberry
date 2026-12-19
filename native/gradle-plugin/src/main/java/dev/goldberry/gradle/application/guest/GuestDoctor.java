package dev.goldberry.gradle.application.guest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.library.NativeVariant;
import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Checks one declared guest plan and its local inputs without downloading or executing anything.
@UntrackedTask(because = "Reports current local prerequisites on each invocation")
public abstract class GuestDoctor extends DefaultTask {
    @Internal
    public abstract Property<GuestPlan> getPlan();

    @Internal
    public abstract Property<String> getBuildTask();

    @Internal
    public abstract Property<String> getHostClassifier();

    @Internal
    abstract Property<LinuxBackend> getBackend();

    @Internal
    public abstract DirectoryProperty getWorkspace();

    @Internal
    public abstract DirectoryProperty getApplicationDirectory();

    /// Local prebuilt VM directory, relative to the settings directory or absolute.
    @Internal
    public abstract Property<String> getMacosImage();

    /// Reports planned inputs separately from installed capabilities.
    @TaskAction
    public void diagnose() {
        var plan = getPlan().get();
        var profile = plan.profile();
        var target = profile.target();
        var log = getLogger();
        log.lifecycle("Goldberry guest {} (classifier {}, GraalVM {})", target.id(), target.classifier(),
                profile.graalvmVersion());
        var task = getBuildTask().map(name -> GuestContext.task(plan.applicationProject(), name));
        log.lifecycle("  Project Wrapper: {} {}", plan.wrapper(), task.getOrElse(plan.compileTask()));
        if (target == GuestTarget.LINUX_ARM64 && (!task.isPresent() || getBuildTask().get().equals(GuestPackage.TASK))) {
            log.lifecycle("  Linux ARM64 requires a custom execution.buildTask and execution.workspaceInputs.");
        }
        log.lifecycle("  Guest candidate: Native Build Tools {} on JDK 25.", NativeBuildTools.VERSION);
        GraalVmArchive.candidate(profile).ifPresentOrElse(
                archive -> log.lifecycle("  Candidate archive: {} (expected SHA-256 {})",
                        archive.fileName(), archive.sha256()),
                () -> log.lifecycle("  No pinned guest archive for GraalVM {}.", profile.graalvmVersion()));
        var root = getWorkspace().get().getAsFile().toPath();
        GuestWrapper.inspect(root, plan.wrapper()).forEach(finding -> log.lifecycle("  {}", finding));
        if (target == GuestTarget.MACOS_ARM64) {
            var directory = getMacosImage().getOrElse("");
            var missing = MacosImage.missing(root, directory);
            if (missing.isEmpty()) {
                log.lifecycle("  Prebuilt macOS VM files found. Boot compatibility is unverified.");
            } else {
                var reason = directory.isBlank() ? "No prebuilt macOS VM specified."
                        : "Incomplete prebuilt macOS VM. Check these missing or invalid files ("
                                + String.join(", ", missing) + ").";
                log.warn("  WARNING  {} Set -P{}=<dir> to check an existing image.\n"
                        + "  Creating an image contacts Apple for personalization and may download several GB.\n"
                        + "  Apple's standard macOS license requires an eligible Mac running macOS, including for testing. "
                        + "Check https://www.apple.com/legal/sla/\n"
                        + "  This check downloads nothing and creates no VM.", reason, MacosImage.PROPERTY);
            }
        }
        var host = GuestTarget.defaultForHost(getHostClassifier().get());
        if (getBackend().isPresent()) {
            var backend = getBackend().get();
            log.lifecycle("  Host: {}, planned backend: {} (policy {})", getHostClassifier().get(),
                    backend.description, plan.emulation());
            backend.blocker(getHostClassifier().get(), plan).ifPresent(reason -> log.lifecycle("  Blocked: {}", reason));
            if (backend == LinuxBackend.X64_KVM) {
                var device = Path.of("/dev/kvm");
                log.lifecycle("  /dev/kvm: {}", Files.isReadable(device) && Files.isWritable(device)
                        ? "accessible, boot unverified" : "missing or inaccessible");
            }
        } else if (host.isEmpty()) {
            log.lifecycle("  No managed runtime profile for this host.");
        } else {
            var required = target.requiresEmulationOn(host.get());
            log.lifecycle("  Host: {}, CPU emulation: {} (policy {})", host.get().id(),
                    required ? "required" : "same architecture", plan.emulation());
            if (required && plan.emulation() == EmulationPolicy.DENY) {
                log.lifecycle("  Cross-architecture build blocked. Set execution.emulation to EmulationPolicy.ALLOW.");
            }
        }
        var project = getApplicationDirectory().get().getAsFile().toPath();
        plan.nativePlan().libraries().forEach((name, variant) ->
                log.lifecycle("  Runtime {}: {} ({})", name, variant.entryFile(), source(variant, project)));
        log.lifecycle("  Planning only. No guest was started.");
    }

    static String source(NativeVariant variant, Path project) {
        var source = variant.source();
        if (source instanceof NativeSource.GuestTask task) {
            return "pending guest task " + task.taskPath();
        }
        if (source instanceof NativeSource.Module module) {
            return "unresolved module " + module.coordinate();
        }
        var local = (NativeSource.Local) source;
        var path = project.resolve(local.path());
        try {
            var root = path.toRealPath();
            if (!root.startsWith(project.toRealPath())) {
                throw new GradleException("Local source " + local.path() + " resolves outside the declaring project.");
            }
            var directory = Files.isDirectory(root);
            var entry = directory ? root.resolve(variant.entryFile()).toRealPath() : root;
            if (!entry.startsWith(root)) {
                throw new GradleException("Native entry " + variant.entryFile() + " resolves outside " + local.path());
            }
            if (Files.isRegularFile(entry) && (directory || path.getFileName().toString().equals(variant.entryFile()))) {
                return "local " + local.path();
            }
        } catch (NoSuchFileException missing) {
            // A missing prerequisite is a finding for the doctor.
        } catch (IOException failure) {
            throw new GradleException("Cannot inspect local native source " + local.path(), failure);
        }
        return "missing local entry under " + local.path();
    }
}
