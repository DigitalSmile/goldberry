package dev.goldberry.gradle.application.guest;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;

/// Execution constraints for a managed application build.
public interface GuestExecution {
    /// Whether CPU emulation is permitted. Defaults to [EmulationPolicy#DENY].
    Property<EmulationPolicy> getEmulation();

    /// Additional files and subtrees relative to the settings directory. A custom task supplies its entire input list.
    ListProperty<String> getWorkspaceInputs();

    /// Optional application task replacing the standard guest test and distribution tasks.
    Property<String> getBuildTask();

    /// Required executable relative to the distribution. Defaults to `bin/<name>` for the standard JVM build.
    Property<String> getExecutable();

    /// Arguments for a smoke check of the packaged application. An empty list leaves the application closed.
    ListProperty<String> getSmokeArgs();
}
