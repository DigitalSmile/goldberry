package dev.goldberry.gradle.application.guest.model;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

/// A guest selector and its corresponding published Goldberry classifier.
/// A selector alone makes no promise about available images or host acceleration.
public enum GuestTarget {
    LINUX_X64("linux-x64", "linux-x64", "LinuxX64"),
    LINUX_ARM64("linux-arm64", "linux-aarch64", "LinuxArm64"),
    WINDOWS_X64("windows-x64", "windows-x64", "WindowsX64"),
    MACOS_ARM64("macos-arm64", "macos-aarch64", "MacosArm64");

    private final String id;
    private final String classifier;
    private final String taskSuffix;

    GuestTarget(String id, String classifier, String taskSuffix) {
        this.id = id;
        this.classifier = classifier;
        this.taskSuffix = taskSuffix;
    }

    /// Canonical guest ID used in the application build and job records.
    public String id() {
        return id;
    }

    /// Existing classifier used when resolving framework libraries for this guest.
    public String classifier() {
        return classifier;
    }

    /// Platform part of the corresponding Gradle task name.
    public String taskSuffix() {
        return taskSuffix;
    }

    /// Only hosts with a planned worker package have an implicit guest.
    public static Optional<GuestTarget> defaultForHost(String classifier) {
        return Arrays.stream(values())
                .filter(target -> target != WINDOWS_X64 && target.classifier.equals(classifier))
                .findFirst();
    }

    /// Cross-architecture execution always needs explicit emulation permission.
    public boolean requiresEmulationOn(GuestTarget host) {
        return id.endsWith("-arm64") != host.id.endsWith("-arm64");
    }

    /// Parses a guest ID, keeping published classifier spelling out of selectors.
    public static GuestTarget parse(String id) {
        return Arrays.stream(values()).filter(target -> target.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown Goldberry guest target '" + id
                        + "'. Choose " + Arrays.stream(values()).map(GuestTarget::id).collect(Collectors.joining(", "))));
    }
}
