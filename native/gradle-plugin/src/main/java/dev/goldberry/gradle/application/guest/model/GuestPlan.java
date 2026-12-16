package dev.goldberry.gradle.application.guest.model;

import java.io.Serializable;
import java.util.Objects;

import dev.goldberry.gradle.application.guest.library.DeclaredNativePlan;

/// Immutable application request before a workspace, image or job is allocated.
/// Only the guest evaluates producer task paths and computes output digests.
public record GuestPlan(int schemaVersion, String applicationProject, GuestProfile profile,
        EmulationPolicy emulation, DeclaredNativePlan nativePlan) implements Serializable {
    public static final int SCHEMA_VERSION = 1;

    public GuestPlan {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported guest plan schema " + schemaVersion);
        }
        if (!applicationProject.equals(":") && !applicationProject.matches("(?::[^:/\\\\]+)+")) {
            throw new IllegalArgumentException("Expected an absolute Gradle application project path.");
        }
        Objects.requireNonNull(emulation);
        if (profile.target() != nativePlan.target()) {
            throw new IllegalArgumentException("Native plan for " + nativePlan.target().id()
                    + " cannot be used for " + profile.target().id() + ".");
        }
    }

    /// The Wrapper script in the workspace root for this operating system.
    public String wrapper() {
        return profile.target() == GuestTarget.WINDOWS_X64 ? "gradlew.bat" : "gradlew";
    }

    /// Absolute application task path, including for a root project.
    public String compileTask() {
        return (applicationProject.equals(":") ? "" : applicationProject) + ":nativeCompile";
    }
}
