package dev.goldberry.gradle.application.guest;

import org.gradle.api.provider.Property;

/// Toolchain requested for managed application builds.
public interface GuestToolchain {
    /// Exact GraalVM 25 release requested in the guest. Independent of the host installation.
    Property<String> getGraalvmVersion();
}
