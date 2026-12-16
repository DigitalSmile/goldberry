package dev.goldberry.gradle.application.guest.library;

import java.io.Serializable;
import java.util.Map;
import java.util.Set;

import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// A logical runtime dependency. An empty restriction set requires a variant on
/// every requested target. Declaring a variant never enables a build target.
public record RuntimeLibrary(String name, Set<GuestTarget> targets, Map<GuestTarget, NativeVariant> variants)
        implements Serializable {
    public RuntimeLibrary {
        NativePaths.segment("library name", name);
        targets = Set.copyOf(targets);
        variants = Map.copyOf(variants);
    }
}
