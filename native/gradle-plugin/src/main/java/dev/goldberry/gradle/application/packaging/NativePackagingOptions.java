package dev.goldberry.gradle.application.packaging;

import org.gradle.api.Action;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;

/// Application metadata used when building and verifying host packages.
public interface NativePackagingOptions {
    /// Display name in the desktop menu. Defaults to the Gradle application name.
    @Input
    Property<String> getName();

    /// Stable package identity across upgrades, for example `com.example.counter`.
    @Input
    Property<String> getIdentifier();

    /// Application version independent of the toolkit release.
    @Input
    Property<String> getVersion();

    /// Publisher shown in package metadata.
    @Input
    Property<String> getVendor();

    /// Optional host icon (PNG on Linux, ICO on Windows, ICNS on macOS).
    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    RegularFileProperty getIcon();

    /// Linux package settings.
    @Nested
    Linux getLinux();

    /// Configures the Linux package formats.
    default void linux(Action<? super Linux> configure) {
        configure.execute(getLinux());
    }

    /// Windows installer settings.
    @Nested
    Windows getWindows();

    /// Configures WiX and Authenticode.
    default void windows(Action<? super Windows> configure) {
        configure.execute(getWindows());
    }

    /// macOS installer settings.
    @Nested
    Macos getMacos();

    /// Configures the application bundle and disk image.
    default void macos(Action<? super Macos> configure) {
        configure.execute(getMacos());
    }

    /// Settings applied to the selected host format.
    interface Platform {
        /// Defaults to the host format (`deb`, `msi` or `dmg`).
        @Input
        ListProperty<String> getFormats();

        /// Sign and verify the artifact with the host tools. Defaults to false.
        @Input
        Property<Boolean> getSigning();

        /// Full public key fingerprint (Linux) or certificate thumbprint (Windows and macOS).
        @Optional
        @Input
        Property<String> getSigningKey();
    }

    /// Linux DEB and optional detached OpenPGP signature.
    interface Linux extends Platform {}

    /// Windows MSI and optional Authenticode signature.
    interface Windows extends Platform {
        /// RFC 3161 timestamp service for signed builds.
        @Optional
        @Input
        Property<String> getTimestampUrl();
    }

    /// macOS DMG and optional Developer ID signing.
    interface Macos extends Platform {
        /// Defaults to the signing setting.
        @Input
        Property<Boolean> getNotarization();

        /// Name of a keychain profile for notarytool.
        @Optional
        @Input
        Property<String> getNotaryProfile();

        /// Application-specific explanation shown when requesting camera access.
        @Optional
        @Input
        Property<String> getCameraUsageDescription();

        /// Application-specific explanation shown when requesting microphone access.
        @Optional
        @Input
        Property<String> getMicrophoneUsageDescription();
    }
}
