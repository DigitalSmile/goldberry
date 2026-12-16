package dev.goldberry.gradle.weave;

import org.gradle.api.Action;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

import dev.goldberry.gradle.application.guest.GuestExecution;
import dev.goldberry.gradle.application.guest.GuestTargets;
import dev.goldberry.gradle.application.guest.GuestToolchain;
import dev.goldberry.gradle.application.guest.dsl.GuestLibraries;
import dev.goldberry.gradle.application.nativeimage.NativeResourceOptions;
import dev.goldberry.gradle.application.packaging.NativePackagingOptions;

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

    /// Whether the Java class lifecycle runs model weaving. Defaults to false
    /// unless `-Pgoldberry.nativeImage=true` is set. Catalogue weaving runs
    /// independently of this setting.
    public abstract Property<Boolean> getNativeImage();

    /// Destinations for JVM distributions and native builds when the application plugin is applied.
    /// Defaults to the host target. `-Pgoldberry.targets` overrides this list.
    public abstract ListProperty<String> getTargets();

    /// Managed guest destinations for `goldberryDoctor`.
    @Nested
    public abstract GuestTargets getGuestTargets();

    /// Registers guest targets independently of the distribution classifier list.
    public void targets(Action<? super GuestTargets> configure) {
        configure.execute(getGuestTargets());
    }

    /// Managed guest toolchain request.
    @Nested
    public abstract GuestToolchain getToolchain();

    /// Configures the toolchain requested in the guest.
    public void toolchain(Action<? super GuestToolchain> configure) {
        configure.execute(getToolchain());
    }

    /// Common guest execution constraints.
    @Nested
    public abstract GuestExecution getExecution();

    /// Configures common execution constraints for managed guests.
    public void execution(Action<? super GuestExecution> configure) {
        configure.execute(getExecution());
    }

    /// Application runtime libraries for guest planning.
    @Nested
    public abstract GuestLibraries getNativeLibraries();

    /// Declares runtime library sources by guest target.
    public void nativeLibraries(Action<? super GuestLibraries> configure) {
        configure.execute(getNativeLibraries());
    }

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

    /// Application identity and installer settings for native packages.
    @Nested
    public abstract NativePackagingOptions getPackaging();

    /// Configures packaging independently of the native compiler and toolkit version.
    public void packaging(Action<? super NativePackagingOptions> configure) {
        configure.execute(getPackaging());
    }

    /// The GitHub `owner/repository` that hosts the native build workflow.
    public abstract Property<String> getGithubRepository();

    /// Filename of the dispatchable native build workflow in `.github/workflows/`.
    public abstract Property<String> getGithubWorkflow();

    /// Branch or tag that selects the workflow definition for hosted native builds.
    public abstract Property<String> getGithubRef();

    /// Credentials for hosted native builds. Defaults to the `GITHUB_TOKEN` environment variable.
    public abstract Property<String> getGithubToken();
}
