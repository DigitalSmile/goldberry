package dev.goldberry.gradle.application;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.gradle.api.GradleException;

/// A published Goldberry native target.
public enum HostTarget {
    LINUX_X64("linux-x64"),
    LINUX_AARCH64("linux-aarch64"),
    MACOS_AARCH64("macos-aarch64"),
    WINDOWS_X64("windows-x64");

    private final String classifier;

    HostTarget(String classifier) {
        this.classifier = classifier;
    }

    /// Platform ID shared by dependency classifiers and application target selectors.
    public String classifier() {
        return classifier;
    }

    /// Classifier in upper camel case for target-specific Gradle tasks.
    public String taskSuffix() {
        return Arrays.stream(classifier.split("-"))
                .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1))
                .collect(Collectors.joining());
    }

    List<String> platformArguments() {
        return this == MACOS_AARCH64 ? List.of("-XstartOnFirstThread") : List.of();
    }

    /// Validates and deduplicates the selected classifiers, retaining their order.
    public static List<HostTarget> parseTargets(List<String> classifiers) {
        if (classifiers.isEmpty()) {
            throw invalidTarget("empty list");
        }
        return classifiers.stream().map(String::strip)
                .map(classifier -> Arrays.stream(values())
                        .filter(target -> target.classifier.equals(classifier))
                        .findFirst()
                        .orElseThrow(() -> invalidTarget("'" + classifier + "'")))
                .distinct()
                .toList();
    }

    /// Normalizes OS and CPU names without requiring a published classifier.
    public static String platform(String osName, String osArch) {
        var os = osName.toLowerCase(Locale.ROOT);
        if (os.startsWith("mac") || os.equals("darwin")) {
            os = "macos";
        } else if (os.startsWith("windows")) {
            os = "windows";
        }
        var arch = switch (osArch.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64", "x64" -> "x64";
            case "aarch64", "arm64" -> "aarch64";
            default -> osArch;
        };
        return os + "-" + arch;
    }

    static HostTarget detect(String osName, String osArch) {
        var classifier = platform(osName, osArch);
        return Arrays.stream(values())
                .filter(target -> target.classifier.equals(classifier))
                .findFirst()
                .orElseThrow(() -> new GradleException("Goldberry has no native classifier for " + osName + " ("
                        + osArch + "). Published targets: " + publishedTargets()));
    }

    private static GradleException invalidTarget(String target) {
        return new GradleException("Invalid Goldberry target " + target + ". Published targets: " + publishedTargets());
    }

    private static String publishedTargets() {
        return Arrays.stream(values()).map(HostTarget::classifier).collect(Collectors.joining(", "));
    }
}
