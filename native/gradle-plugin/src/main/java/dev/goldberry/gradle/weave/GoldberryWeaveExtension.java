package dev.goldberry.gradle.weave;

import org.gradle.api.provider.Property;

/// Configures Goldberry weaving through the `goldberry` block.
///
/// ```groovy
/// goldberry {
///     nativeImage = true
/// }
/// ```
///
/// Read more: [Ahead-of-time binding](https://goldberry.dev/docs/ahead-of-time-binding.html).
public abstract class GoldberryWeaveExtension {

    /// The extension name in a build script.
    public static final String NAME = "goldberry";

    /// The version of `dev.goldberry:goldberry-weaver` to run. Defaults to the
    /// plugin's version.
    public abstract Property<String> getWeaverVersion();

    /// Whether the Java class lifecycle runs model weaving. Defaults to false
    /// unless `-Pgoldberry.nativeImage=true` is set. Catalogue weaving runs
    /// independently of this setting.
    public abstract Property<Boolean> getNativeImage();
}
