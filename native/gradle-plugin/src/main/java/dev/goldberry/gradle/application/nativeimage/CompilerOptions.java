package dev.goldberry.gradle.application.nativeimage;

import org.gradle.api.Action;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

/// Native compiler and destination settings in the optional `goldberry.compiler` block.
/// GraalVM builds executables for the machine running Gradle. The target list
/// selects JVM distribution contents, archive inputs and hosted builds.
///
/// Read more: [Installing Goldberry with Gradle](https://goldberry.dev/docs/getting-started/installing.html#gradle).
public abstract class CompilerOptions {
    /// Compiler to use. Defaults to `graalvm`, the only supported value.
    public abstract Property<String> getType();

    /// Whether the Java class lifecycle runs model weaving. Defaults to false
    /// unless `-Pgoldberry.nativeImage=true` is set. Catalogue weaving runs
    /// independently of this setting.
    public abstract Property<Boolean> getNativeImage();

    /// Destinations for JVM distributions, native archives and hosted builds.
    /// Defaults to the host target. `-Pgoldberry.targets` overrides this list.
    public abstract ListProperty<String> getTargets();

    /// GraalVM for JDK 25. Defaults to `GRAALVM_HOME` or a detected Gradle toolchain.
    public abstract DirectoryProperty getGraalvmHome();

    /// Additional arguments for `native-image`, with one list element per argument.
    public abstract ListProperty<String> getNativeImageArgs();

    /// Host native builds embed the classifier libraries by default (`embedded`).
    /// Set `dynamic` to install verified libraries beside the executable or
    /// `static` to link verified archives into the executable on Linux and macOS.
    public abstract Property<String> getNativeLinkage();

    /// Extra resource globs for the application module in a native image.
    public abstract ListProperty<String> getNativeResources();

    /// Placement of application assets for the host executable.
    @Nested
    public abstract NativeResourceOptions getResources();

    /// Configures application resource placement independently of native linkage.
    public void resources(Action<? super NativeResourceOptions> configure) {
        configure.execute(getResources());
    }
}
