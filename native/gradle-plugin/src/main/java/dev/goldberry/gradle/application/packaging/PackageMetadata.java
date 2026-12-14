package dev.goldberry.gradle.application.packaging;

import java.nio.file.Path;

import org.gradle.api.GradleException;

/// Application identity shared by the host installer and the final artifact check.
record PackageMetadata(String name, String identifier, String version, String vendor, String target,
        String executable, Path icon) {
    PackageMetadata {
        var pattern = target.startsWith("linux-") ? "[a-z0-9][a-z0-9+.-]+" : "[A-Za-z0-9][A-Za-z0-9.-]+";
        if (!identifier.matches(pattern) || identifier.endsWith(".") && !target.startsWith("linux-")) {
            throw new GradleException("Set goldberry.packaging.identifier to a package name such as com.example.counter.");
        }
        for (var value : new String[] {name, version, vendor, executable}) {
            if (value.isBlank() || value.chars().anyMatch(Character::isISOControl)) {
                throw new GradleException("Use nonempty single lines for the application name, version and vendor.");
            }
        }
        for (var value : new String[] {name, version, executable}) {
            if (value.contains("/") || value.contains("\\") || value.equals(".") || value.equals("..")) {
                throw new GradleException("Application names and versions cannot contain paths.");
            }
        }
    }
}
