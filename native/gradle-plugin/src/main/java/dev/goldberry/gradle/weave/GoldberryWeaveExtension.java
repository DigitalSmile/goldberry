package dev.goldberry.gradle.weave;

import org.gradle.api.Action;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;

import dev.goldberry.gradle.application.library.dsl.RuntimeLibraries;
import dev.goldberry.gradle.application.nativeimage.CompilerOptions;
import dev.goldberry.gradle.application.packaging.NativePackagingOptions;

/// Configures the Goldberry application plugin through the `goldberry` block.
///
/// ```groovy
/// goldberry {
///     compiler {
///         type = "graalvm"
///         nativeImage = true
///     }
/// }
/// ```
///
/// Read more: [Ahead-of-time binding](https://goldberry.dev/docs/ahead-of-time-binding.html).
public abstract class GoldberryWeaveExtension {

    /// The extension name in a build script.
    public static final String NAME = "goldberry";

    /// Native compiler settings. The default compiler is GraalVM.
    @Nested
    public abstract CompilerOptions getCompiler();

    /// Configures the compiler for applications or library weaving.
    public void compiler(Action<? super CompilerOptions> configure) {
        configure.execute(getCompiler());
    }

    /// Application runtime libraries for local builds.
    @Nested
    public abstract RuntimeLibraries getNativeLibraries();

    /// Declares runtime library sources by target.
    public void nativeLibraries(Action<? super RuntimeLibraries> configure) {
        configure.execute(getNativeLibraries());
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
