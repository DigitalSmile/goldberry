package dev.goldberry.gradle.application.nativeimage;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/// Where selected application resources live in a native build.
public interface NativeResourceOptions {
    /// `embedded` by default. Choose `external` for all selected resources or `hybrid` for a subset.
    Property<String> getMode();

    /// Application JAR paths to move beside the executable in hybrid mode.
    ListProperty<String> getExternal();
}
