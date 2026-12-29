package dev.goldberry.gradle.application.packaging;

import java.util.List;
import java.util.Locale;

import org.gradle.api.GradleException;

import dev.goldberry.gradle.application.progress.BuildProgress;

/// Host installer selected by a local build or a target's workflow runner.
public enum InstallerFormat {
    DEB("linux", "nativePackageDeb", BuildProgress.Step.PACKAGE),
    MSI("windows", "nativePackageMsi", BuildProgress.Step.MSI),
    DMG("macos", "nativePackageDmg", BuildProgress.Step.DMG);

    final String platform;
    final String task;
    final BuildProgress.Step step;

    InstallerFormat(String platform, String task, BuildProgress.Step step) {
        this.platform = platform;
        this.task = task;
        this.step = step;
    }

    /// Returns the supported package type for a native classifier.
    public static InstallerFormat forTarget(String target) {
        return switch (target) {
            case "linux-x64", "linux-aarch64" -> DEB;
            case "windows-x64" -> MSI;
            case "macos-aarch64" -> DMG;
            default -> throw new GradleException("Unsupported installer target " + target);
        };
    }

    /// The format's DSL name and filename extension without a leading dot.
    public String extension() {
        return name().toLowerCase(Locale.ROOT);
    }

    NativePackagingOptions.Platform options(NativePackagingOptions packaging) {
        return switch (this) {
            case DEB -> packaging.getLinux();
            case MSI -> packaging.getWindows();
            case DMG -> packaging.getMacos();
        };
    }

    void requireHost(String target, NativePackagingOptions packaging, String linkage) {
        if (forTarget(target) != this) {
            throw new GradleException(task + " requires a " + platform + " host. Use nativePackage for " + target + ".");
        }
        var settings = options(packaging);
        if (!settings.getFormats().get().equals(List.of(extension()))) {
            throw new GradleException("Set goldberry.packaging." + platform + ".formats to ['" + extension() + "'].");
        }
        if (this == DMG && settings.getSigning().get() && linkage.equals("embedded")) {
            throw new GradleException("Signed macOS applications require goldberry.compiler.nativeLinkage = 'dynamic' or 'static' "
                    + "so that the signing tools can sign all native code.");
        }
    }

    NativeInstaller installer(PackageMetadata metadata, NativePackagingOptions packaging) {
        var options = options(packaging);
        boolean signed = options.getSigning().get();
        var key = signed ? options.getSigningKey().getOrElse("") : "";
        return switch (this) {
            case DEB -> new DebianPackage(metadata);
            case MSI -> new WindowsInstaller(metadata, signed, key, packaging.getWindows().getTimestampUrl().getOrElse(""));
            case DMG -> {
                var mac = packaging.getMacos();
                yield new MacInstaller(metadata, signed, key, mac.getNotarization().get(),
                        mac.getNotaryProfile().getOrElse(""), mac.getCameraUsageDescription().getOrNull(),
                        mac.getMicrophoneUsageDescription().getOrNull());
            }
        };
    }
}
