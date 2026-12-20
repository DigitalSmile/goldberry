package dev.goldberry.gradle.application.library;

import java.io.Serializable;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import dev.goldberry.gradle.application.HostTarget;

/// Sources requested for one target, ordered by logical name.
public record DeclaredNativePlan(HostTarget target, Map<String, NativeVariant> libraries) implements Serializable {
    public DeclaredNativePlan {
        Objects.requireNonNull(target);
        var sorted = new TreeMap<String, NativeVariant>();
        libraries.forEach((name, variant) -> {
            NativePaths.segment("library name", name);
            sorted.put(name, Objects.requireNonNull(variant));
        });
        libraries = Collections.unmodifiableMap(sorted);
    }

    /// A target with no application-specific native dependencies.
    public static DeclaredNativePlan empty(HostTarget target) {
        return new DeclaredNativePlan(target, Map.of());
    }

    /// Requires one variant for every applicable library and rejects duplicate declarations.
    public static DeclaredNativePlan select(HostTarget target, List<RuntimeLibrary> declarations) {
        var names = new HashSet<String>();
        var selected = new TreeMap<String, NativeVariant>();
        for (var library : declarations) {
            if (!names.add(library.name())) {
                throw new IllegalArgumentException("Duplicate native library '" + library.name() + "'.");
            }
            if (!library.targets().isEmpty() && !library.targets().contains(target)) {
                continue;
            }
            var variant = library.variants().get(target);
            if (variant == null) {
                throw new IllegalArgumentException(
                        "Missing native variant for '" + library.name() + "' on " + target.classifier() + ".");
            }
            selected.put(library.name(), variant);
        }
        return new DeclaredNativePlan(target, selected);
    }
}
