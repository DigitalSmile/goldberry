package dev.goldberry.gradle.application.guest;

import org.gradle.api.provider.Property;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;

/// Execution constraints for a managed application build.
public interface GuestExecution {
    /// Whether CPU emulation is permitted. Defaults to [EmulationPolicy#DENY].
    Property<EmulationPolicy> getEmulation();
}
