package dev.goldberry.gradle.application.guest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Nested;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Managed guest destinations. Each convenience method registers one destination.
/// Use [#named] for subsequent changes. This list is independent of JVM distributions.
public abstract class GuestTargets {
    private final Map<GuestTarget, Options> targets = new LinkedHashMap<>();

    @Inject
    protected abstract ObjectFactory getObjects();

    /// Registers Linux on x86-64.
    public void linuxX64() {
        register(GuestTarget.LINUX_X64);
    }

    /// Registers Linux on ARM64.
    public void linuxArm64() {
        register(GuestTarget.LINUX_ARM64);
    }

    /// Registers Windows on x86-64.
    public void windowsX64() {
        register(GuestTarget.WINDOWS_X64);
    }

    /// Registers macOS on Apple Silicon.
    public void macosArm64() {
        register(GuestTarget.MACOS_ARM64);
    }

    private void register(GuestTarget target) {
        if (targets.containsKey(target)) {
            throw new GradleException("Guest target " + target.id() + " is already registered. Use named(\""
                    + target.id() + "\") to change its settings.");
        }
        targets.put(target, getObjects().newInstance(Options.class));
    }

    /// Configures a previously registered target by its canonical ID.
    public void named(String id, Action<? super Options> configure) {
        var options = targets.get(GuestTarget.parse(id));
        if (options == null) {
            throw new GradleException("Register guest target " + id + " before using named().");
        }
        configure.execute(options);
    }

    List<GuestTarget> declared() {
        return List.copyOf(targets.keySet());
    }

    Provider<EmulationPolicy> emulation(GuestTarget target, Provider<EmulationPolicy> common) {
        var options = targets.get(target);
        return options == null ? common : options.getExecution().getEmulation().orElse(common);
    }

    /// Settings local to one target. Unset values inherit the common settings.
    public abstract static class Options {
        /// Execution constraints for this target.
        @Nested
        public abstract GuestExecution getExecution();

        /// Overrides common execution settings.
        public void execution(Action<? super GuestExecution> configure) {
            configure.execute(getExecution());
        }
    }
}
