package dev.goldberry.gradle.application.guest.dsl;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.file.Directory;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Nested;

import dev.goldberry.gradle.application.guest.library.DeclaredNativePlan;
import dev.goldberry.gradle.application.guest.library.RuntimeLibrary;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Runtime dependencies in the application's `nativeLibraries` block.
/// Declaring a variant never adds a build target or schedules a producer.
public abstract class GuestLibraries {
    private final Map<String, Library> libraries = new LinkedHashMap<>();

    @Inject
    protected abstract ObjectFactory getObjects();

    @Inject
    protected abstract ProviderFactory getProviders();

    /// Declares one logical runtime library. Each name must be unique.
    public void runtime(String name, Action<? super Library> configure) {
        var library = getObjects().newInstance(Library.class);
        if (libraries.putIfAbsent(name, library) != null) {
            throw new GradleException("Duplicate runtime library '" + name + "'.");
        }
        configure.execute(library);
    }

    /// Snapshots only the selected declarations when queried. No files or modules are resolved.
    public Provider<DeclaredNativePlan> plan(GuestTarget target, Directory projectDirectory) {
        return getProviders().provider(() -> {
            var selected = new ArrayList<RuntimeLibrary>();
            libraries.forEach((name, library) -> {
                var targets = library.targets;
                var variant = library.getVariants().entries.get(target);
                var required = targets.isEmpty() || targets.contains(target);
                selected.add(new RuntimeLibrary(name, targets, required && variant != null
                        ? Map.of(target, variant.snapshot(name, target, projectDirectory)) : Map.of()));
            });
            return DeclaredNativePlan.select(target, selected);
        });
    }

    /// A logical dependency required on every target by default.
    public abstract static class Library {
        private final Set<GuestTarget> targets = EnumSet.noneOf(GuestTarget.class);

        /// Restricts this library to the given guest IDs. Repeated calls add to the set.
        public void onlyOn(String... targetIds) {
            if (targetIds.length == 0) {
                throw new GradleException("Specify at least one guest target in onlyOn().");
            }
            for (var id : targetIds) {
                targets.add(GuestTarget.parse(id));
            }
        }

        /// Sources for each guest.
        @Nested
        public abstract Variants getVariants();

        /// Configures sources by guest target.
        public void variants(Action<? super Variants> configure) {
            configure.execute(getVariants());
        }
    }

    /// The sources of one library, with at most one variant per guest.
    public abstract static class Variants {
        private final Map<GuestTarget, GuestVariant> entries = new EnumMap<>(GuestTarget.class);

        @Inject
        protected abstract ObjectFactory getObjects();

        /// Declares the Linux x64 variant.
        public void linuxX64(Action<? super GuestVariant> configure) {
            add(GuestTarget.LINUX_X64, configure);
        }

        /// Declares the Linux ARM64 variant.
        public void linuxArm64(Action<? super GuestVariant> configure) {
            add(GuestTarget.LINUX_ARM64, configure);
        }

        /// Declares the Windows x64 variant.
        public void windowsX64(Action<? super GuestVariant> configure) {
            add(GuestTarget.WINDOWS_X64, configure);
        }

        /// Declares the macOS ARM64 variant.
        public void macosArm64(Action<? super GuestVariant> configure) {
            add(GuestTarget.MACOS_ARM64, configure);
        }

        private void add(GuestTarget target, Action<? super GuestVariant> configure) {
            var variant = getObjects().newInstance(GuestVariant.class);
            if (entries.putIfAbsent(target, variant) != null) {
                throw new GradleException("Duplicate native variant for " + target.id() + ".");
            }
            configure.execute(variant);
        }
    }
}
