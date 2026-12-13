# goldberry-gradle-plugin

The Maven artifact is `dev.goldberry:goldberry-gradle-plugin`. Use
`dev.goldberry.application` for build-time catalogue and model generation
in applications and libraries. Applications also apply Gradle's built-in
`application` plugin for JVM launches, distributions and host executables.

> [!NOTE]
> JVM launches, portable distributions and host executable tasks are available
> from a development build. The local publication rehearsal stages both
> plugin markers, the toolkit and the native classifiers in a Maven repository.
> The application marker is pending Maven Central publication.
> Hosted collection is implemented in development. Live runner verification
> remains open. [Publication rehearsal](../releasing.md#rehearsing-locally) ·
> [Hosted build verification](../gradle-plugin-plan.md#collect-executables-from-live-runners)

## Set up the counter project

Use the Gradle wrapper and the Java module, main class and resources from
the first Java application guide. The plugin release selects the weaver
version. With both plugins applied, Goldberry defaults the Java toolchain
to 25 and adds the BOM at the same release. Declare the `goldberry` library
in your dependencies.
[Counter fixture](../../native/gradle-plugin/src/test/fixtures/counter/README.md) ·
[First Java application](../../book/src/getting-started/first-java-application.md)

Use the isolated repository in `pluginManagement` to resolve the plugin
marker and in the project build to resolve the Goldberry libraries.
Replace `/path/to/goldberry-maven` with the repository path and
`<goldberry-version>` with its Goldberry version. Once that version and
marker are available on Maven Central, both repository blocks can use
`mavenCentral()` directly.
[Gradle plugin repositories](https://docs.gradle.org/current/userguide/plugins_intermediate.html#sec:custom_plugin_repositories)

**Groovy · `settings.gradle`**

```groovy
pluginManagement {
    repositories {
        maven { url = uri('/path/to/goldberry-maven') }
        mavenCentral()
    }
}

rootProject.name = 'hello'
```

**Kotlin · `settings.gradle.kts`**

```kotlin
pluginManagement {
    repositories {
        maven { url = uri("/path/to/goldberry-maven") }
        mavenCentral()
    }
}

rootProject.name = "hello"
```

For snapshots hosted by Sonatype, add the snapshots repository to both
repository blocks. In Groovy use
`maven { url = uri('https://central.sonatype.com/repository/maven-snapshots/') }`.
In Kotlin use
`maven { url = uri("https://central.sonatype.com/repository/maven-snapshots/") }`.
[Snapshot installation](../../book/src/getting-started/installing.md#snapshots)

## Configure the application

Apply Gradle's `application` and `dev.goldberry.application`, declare the
Goldberry dependency and set `mainModule` and `mainClass` in `application`.
Both DSLs support assigning Gradle properties with `=`.
[Gradle property assignment](https://docs.gradle.org/current/userguide/lazy_configuration.html)

**Groovy · `build.gradle`**

```groovy
plugins {
    id 'application'
    id 'dev.goldberry.application' version '<goldberry-version>'
}

repositories {
    maven { url = uri('/path/to/goldberry-maven') }
    mavenCentral()
}

dependencies {
    implementation 'dev.goldberry:goldberry'
}

application {
    mainModule = 'com.example.hello'
    mainClass = 'com.example.hello.Hello'
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
plugins {
    id("application")
    id("dev.goldberry.application") version "<goldberry-version>"
}

repositories {
    maven { url = uri("/path/to/goldberry-maven") }
    mavenCentral()
}

dependencies {
    implementation("dev.goldberry:goldberry")
}

application {
    mainModule = "com.example.hello"
    mainClass = "com.example.hello.Hello"
}
```

### Application settings

| Setting | Default and behavior |
|---|---|
| `application.mainModule` | Required. The module declared by `module-info.java`. |
| `application.mainClass` | Required. The fully qualified entry point in that module. |
| `application.applicationName` | The Gradle project name. Names the JVM launchers. |
| `application.applicationDefaultJvmArgs` | Empty. Adds the app's JVM arguments to `run` and the generated launch scripts. Goldberry supplies native-access and platform flags for both. |

Gradle's standard Application settings are available in either DSL. The
Java toolchain remains available through `java.toolchain` with JDK 25 as
its Goldberry default. [Gradle Application plugin](https://docs.gradle.org/current/userguide/application_plugin.html)

### Goldberry settings

The optional `nativeImage` setting applies to applications and libraries.
It adds model weaving to `classes` and `testClasses` when `true`. It
defaults to `false` or the existing `-Pgoldberry.nativeImage` value. An
explicit DSL value takes precedence. [Library setup](#use-weaving-in-a-library) ·
[Packaging settings](#packaging-settings)

## Run on the JVM

```sh
./gradlew run
```

Use `./gradlew run --debug-jvm` to attach a debugger. The counter fixture
also supports `run --args=--smoke` to render offscreen and check that its
KDL action updates the counter. On Windows, use `gradlew.bat`.
[Counter fixture](../../native/gradle-plugin/src/test/fixtures/counter/README.md)

`run` adds the host native classifiers and the JVM flags for the selected
Goldberry modules. The `test` source set inherits the same host libraries.
Gradle's ordinary `runtimeClasspath` holds application dependencies and
leaves automatic classifier selection to the launch and packaging tasks.

## Package a JVM distribution

### Packaging settings

Set `goldberry.targets` to the destinations the distribution should support.
It defaults to the current host. The `run` and test classpaths use the host
regardless of the distribution targets.

**Groovy · `build.gradle`**

```groovy
goldberry {
    targets = ['linux-x64', 'windows-x64', 'macos-aarch64']
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
goldberry {
    targets = listOf("linux-x64", "windows-x64", "macos-aarch64")
}
```

Supported target IDs are `linux-x64`, `linux-aarch64`, `macos-aarch64`
and `windows-x64`. Goldberry selects the core classifier for each destination
and adds Media and Vector classifiers when the runtime dependency graph
includes those modules. Camera brings in Media transitively. Goldberry grants
native access to the named modules used by those libraries, including HTML
when present. Apps using the optional litehtml engine declare its classifier
for each required destination. For Linux x64, use
`runtimeOnly 'dev.goldberry:goldberry-html::natives-linux-x64'` in Groovy or
`runtimeOnly("dev.goldberry:goldberry-html::natives-linux-x64")` in Kotlin.
[Optional modules](../../book/src/getting-started/installing.md#optional-modules)

### Packaging commands

| Command | Result |
|---|---|
| `./gradlew distZip` | Build a ZIP in `build/distributions/`. |
| `./gradlew distTar` | Build a TAR in `build/distributions/`. |
| `./gradlew installDist` | Assemble an unpacked distribution under `build/install/`. |

Override the build file for one invocation with
`./gradlew distZip -Pgoldberry.targets=linux-x64,windows-x64`. The archive
contains the application, the selected classifiers, and Unix and Windows
launch scripts. Install JDK 25 on the destination and run the matching
script from `bin/`. The Unix launcher applies `-XstartOnFirstThread` when
it runs on macOS, regardless of the platform that built the archive.
See verification for the current status of destination launches.
[Verification](../verification.md#gradle-application-and-ide-plugin-acceptance)

## Native builds

The host executable tasks build the application for the current OS and CPU.
[Host native verification](../verification.md#gradle-application-and-ide-plugin-acceptance)

### Optional native settings

| `goldberry` property | Type | Default and behavior |
|---|---|---|
| `graalvmHome` | Directory | Unset. Native tasks check an explicit directory, `GRAALVM_HOME`, then a detected GraalVM for JDK 25. Set a project-relative directory with `layout.projectDirectory.dir(...)` or an absolute path with `graalvmHome.fileValue(file(...))`. |
| `nativeImageArgs` | List of strings | Empty. Additional Native Image compiler arguments, with one list element per argument. |
| `nativeLinkage` | String | `embedded` by default. Use `dynamic` for adjacent libraries or `static` to link the selected Goldberry libraries into the host executable. |
| `nativeResources` | List of globs | Empty. Adds application-module resource paths to Native Image. Application KDL and CSS and the toolkit's packaged metadata are included automatically. |
| `resources.mode` | String | `embedded` by default. Choose `external` or `hybrid` to ship files beside the executable. |
| `resources.external` | List of globs | Empty. In hybrid mode, moves matching selected application resources to `resources/`. |

Set `graalvmHome` when you want to use a specific GraalVM installation.
The executable tasks schedule the weaving they need.

**Groovy · `build.gradle`**

```groovy
goldberry {
    graalvmHome = layout.projectDirectory.dir('tools/graalvm-25')
    nativeImageArgs = ['-Ob']
    nativeResources = ['com/example/hello/images/**']
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
goldberry {
    graalvmHome = layout.projectDirectory.dir("tools/graalvm-25")
    nativeImageArgs = listOf("-Ob")
    nativeResources = listOf("com/example/hello/images/**")
}
```

### Native build commands

| Command | Result |
|---|---|
| `./gradlew nativeCompile` | Build the host executable under `build/native/nativeCompile/` using the application name, with `.exe` on Windows. Requires GraalVM for JDK 25 and a host linker. |
| `./gradlew nativeRun` | Build and run the host executable. Pass application arguments with `--args`. |
| `./gradlew nativeImageMetadata` | Run the woven application with the GraalVM tracing agent. Pass application arguments with `--args`. Each run replaces the observations under `build/goldberry/native-metadata/`. |
| `./gradlew goldberryBuildTargets` | Build and collect executables for the selected targets under `build/goldberry/targets/`. The current host builds locally when selected. Other targets use the configured workflow. |

The host `nativeCompile` and `nativeRun` tasks use the current machine's
target. Match GraalVM and the linker to that host.
[Native Image prerequisites](https://www.graalvm.org/jdk25/reference-manual/native-image/#prerequisites)

### Choose where application resources live

Resource placement works with each `nativeLinkage`. The plugin selects
CSS and KDL from the application JAR automatically. Add other files with
`nativeResources`. Use paths from the JAR root with forward slashes.
`*` matches within one path segment and `**` spans directories.

- **Embedded** keeps selected resources in the executable.
- **External** moves all selected resources beside it.
- **Hybrid** moves only selected files that also match `resources.external`.

This example leaves markup embedded and ships the theme, its images and
its fonts separately. Change `mode` to `"external"` and remove the
`external` list to move the markup too.

**Groovy · `build.gradle`**

```groovy
goldberry {
    nativeResources = ['com/example/hello/theme/images/**', 'com/example/hello/theme/fonts/**']
    resources {
        mode = 'hybrid'
        external = ['com/example/hello/theme/**']
    }
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
goldberry {
    nativeResources = listOf("com/example/hello/theme/images/**", "com/example/hello/theme/fonts/**")
    resources {
        mode = "hybrid"
        external = listOf("com/example/hello/theme/**")
    }
}
```

Run `nativeCompile` or `nativeRun`. Copy the `resources/` directory from
`build/native/nativeCompile/` with the executable. Keep the relative paths
intact. A change to external file contents alone reruns staging and leaves
the executable up to date. Adding, removing or moving a selected path
changes the index in the image. Edit source files for persistent changes.
Gradle replaces the staged directory on the next staging run.
When shipping external files, choose an executable name that does not
collide with the `resources/` directory.

Goldberry resolves KDL, stylesheet imports, images and font URLs from
their logical paths, even when an imported stylesheet and its parent
live in different places. For application data, add its path to
`nativeResources` and use `ApplicationResources.open` from
`dev.goldberry.assets`. For example, read a properties file beside
`Hello.class` from a method that declares `throws IOException`.

```java
var labels = new Properties();
try (var input = ApplicationResources.open(Hello.class, "labels.properties")) {
    if (input == null) throw new IOException("Missing labels.properties");
    labels.load(input);
}
```

Only indexed files in the owning application can be read externally.
Missing external files and links outside the resource tree fail with
the path and origin. Keep files accessed directly through Java resource
APIs embedded. Explicit filesystem paths, toolkit resources, classes,
`META-INF/`, JVM launches and tracing keep their existing behavior.
The single-executable `goldberryBuildTargets` task requires embedded resources.

### Ship libraries beside the executable

Set this property in either a Groovy or Kotlin build.

```kotlin
goldberry {
    nativeLinkage = "dynamic"
}
```

Run `nativeCompile` or `nativeRun`. The plugin selects the host archive
even if `goldberry.targets` specifies another platform. In a snapshot
build, supply the [local ZIP and checksum settings](#verify-a-local-native-archive)
on the same command. A numbered plugin can use its
[release archive](#resolve-a-release-archive).

Move the executable and its entire `goldberry-libs/` directory together
from `build/native/nativeCompile/`. The loaders resolve this directory
from the executable location. Explicit library paths still take precedence.
The image omits the native classifier resources. JVM tasks and tracing
continue to use classifiers. `goldberryBuildTargets` currently collects
single embedded executables.

### Link Goldberry into the executable

Set `nativeLinkage` in either Groovy or Kotlin.

```kotlin
goldberry {
    nativeLinkage = "static"
}
```

For a snapshot, point the build at the matching static ZIP and trusted
checksums. For a [numbered release](#resolve-a-release-archive) with
bundled checksums, omit both properties.

```sh
./gradlew nativeCompile \
    -Pgoldberry.nativeArchives=archives \
    -Pgoldberry.nativeChecksums=trusted/SHA256SUMS
```

The plugin uses the host target, GraalVM for JDK 25 and the system linker.
Linux x64 has passed the [relocation check](../verification.md#native-distribution-acceptance).
Linux AArch64 and macOS AArch64 still need host verification. Windows
requires `embedded` or `dynamic`.

Copy the executable from `build/native/nativeCompile/`. The image contains
core, the [selected optional libraries](#packaging-settings) and the Media
and Vector layout tables. It runs without extracting Goldberry libraries.
The host still supplies system libraries such as the C++ runtime.
Distribute the applicable notices from
`build/goldberry/host-libraries/<target>/static/notices/` with your application.

Static builds leave out the WebView shim so the application can start
without a browser engine. Use `embedded` or `dynamic` to package it, or
set `-Dgoldberry.webview.library=<absolute-path>` to supply a compatible
shared shim at launch. Explicit library overrides still take precedence.
JVM runs and tracing continue to use classifiers.

Each execution of `nativeCompile` records its outcome in `build.log` and
`events.jsonl` under `build/goldberry/logs/<build-id>/<target>/`. Successful
builds also record the executable size. Gradle retains the compiler output.

### Verify a local native archive

Use a local ZIP to rehearse a release or check a snapshot. Supplying
`goldberry.nativeArchives` selects local files exclusively. A missing
file fails the task. Snapshots always require this directory.
The command works with either build script language.

```sh
./gradlew goldberryResolveNativeLibraries --linkage=dynamic \
    -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.nativeArchives=archives \
    -Pgoldberry.nativeChecksums=trusted/SHA256SUMS
```

Choose one target and either `dynamic` or `static`. The target defaults to
the configured distribution target, normally the host. Paths are relative
to the application project or absolute. Keep both inputs outside the output
directory. The ZIP name must be
`goldberry-<plugin-version>-<target>-<linkage>.zip`. Supply one matching
`sha256sum` entry with the digest and the exact filename, without a directory.
Obtain that digest from a trusted build or an authenticated release manifest.

The task verifies the digest before unpacking. It checks the declared
version, target, linkage, module ABIs and layout files. It stages core,
the optional libraries selected by the [runtime dependencies](#packaging-settings),
their layouts, notices and the original archive manifest under
`build/goldberry/native-libraries/<target>/<linkage>/`. The manifest
describes the full archive. Inspect the staged directories for the selected
modules. Only use the result of a successful Gradle invocation.

### Resolve a release archive

For a numbered plugin version with native archives, omit
`goldberry.nativeArchives` to use the matching GitHub Release. The signed
plugin JAR supplies the trusted checksums. A separately trusted
`goldberry.nativeChecksums` file overrides the bundled manifest.
Use the [local command](#verify-a-local-native-archive) for rehearsals.

```sh
./gradlew goldberryResolveNativeLibraries --linkage=dynamic \
    -Pgoldberry.targets=linux-x64
```

The task checks for one matching digest before any download. It requests
only `goldberry-<version>-<target>-<linkage>.zip` under the
`DigitalSmile/goldberry` tag `v<version>`. It uses the same verification
and staging rules as the local command. No GitHub token is needed.

Each downloaded ZIP is cached under
`$GRADLE_USER_HOME/caches/goldberry/native-archives/<sha256>/`.
Repeat the command with `--offline` to reuse it after cleaning the
project. Keep any explicit checksum file available. Gradle also needs
the application's dependency metadata available offline. The plugin
checks the ZIP each time it reads the cache. A missing or corrupt ZIP
fails offline. Run again online to fetch a verified replacement.

Both commands record `build.log` and `events.jsonl` under
`build/goldberry/logs/<build-id>/<target>/`. Gradle can reuse verified
task outputs without reading a ZIP or writing a new log. Neither command
inspects machine code or links an executable. `nativeCompile` embeds
the classifier libraries by default.

### Native Image metadata

Keep application metadata in `src/main/resources/META-INF/native-image/<group>/<artifact>/reachability-metadata.json`.
`nativeCompile` uses that file together with metadata packaged in dependency
jars and any metadata inputs you pass explicitly through `nativeImageArgs`.
Goldberry generates module resource registrations for KDL, CSS and
`nativeResources` under `build/goldberry/generated-native-metadata/`.
For external and hybrid resources it registers only the selected files
remaining in the application JAR. With embedded native linkage it registers
the matching classifier payloads on the classpath.
Native Image reads all of these inputs together, preserving your existing
entries and conditions and leaving your source file untouched.
[GraalVM reachability metadata](https://www.graalvm.org/jdk25/reference-manual/native-image/metadata/) · [Metadata directories](https://www.graalvm.org/jdk25/reference-manual/native-image/metadata/AutomaticMetadataCollection/#specify-configuration-files-as-arguments)

`nativeImageMetadata` writes the tracing agent output separately. Review it
and merge the entries you need into your application metadata.

### Configure hosted builds

Suppose you develop on Linux and need native executables for Windows x64
and macOS AArch64. `nativeCompile` produces a Linux executable on your host,
and `distZip` can package a JVM distribution for those destinations locally.
For native executables, push the commit you want to build and run
`./gradlew goldberryBuildTargets -Pgoldberry.targets=windows-x64,macos-aarch64`.
The task sends that exact pushed commit to the matching runners and downloads
the tested executables and smoke logs to `build/goldberry/targets/<target>/`.
The task reports each result and links to the GitHub Actions run. It clears
the selected result directories before building so a failed target cannot
leave a result from an earlier run. A completed target remains available if
another runner fails or the 45-minute workflow wait expires.

Copy the [counter workflow](../../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml)
into `.github/workflows/` in the consumer repository and commit it on the
default branch. Set its application name and smoke test for your application.
The counter uses a bounded `--smoke` run. The checkout on a hosted runner
must resolve the plugin and toolkit dependencies using the repositories
configured in that project.
`githubRepository` selects the repository that hosts the workflow,
`githubWorkflow` selects its file, and `githubRef` selects the branch or tag
that provides the workflow definition. The workflow receives the target list
and the exact `HEAD` commit. A hosted-only request uses the committed version
and warns about uncommitted changes. A request that mixes local and hosted
targets requires a clean Git working tree so both builders use the same commit.
A local-only request uses the current source tree and needs no GitHub settings.

| `goldberry` property | Type | Hosted build value |
|---|---|---|
| `githubRepository` | String | The repository in `owner/repository` form. |
| `githubWorkflow` | String | The dispatchable YAML filename in `.github/workflows/`. |
| `githubRef` | String | The branch or tag of the workflow definition. |
| `githubToken` | Provider of a string | Defaults to `GITHUB_TOKEN`. The collector reads it for hosted requests. A fine-grained token needs repository Contents read and Actions write access. |

[Workflow dispatch](https://docs.github.com/en/rest/actions/workflows?apiVersion=2026-03-10#create-a-workflow-dispatch-event) · [Read a commit](https://docs.github.com/en/rest/commits/commits?apiVersion=2026-03-10#get-a-commit)

**Groovy · `build.gradle`**

```groovy
goldberry {
    githubRepository = 'example/hello'
    githubWorkflow = 'goldberry-native.yml'
    githubRef = 'main'
    githubToken = providers.environmentVariable('GITHUB_TOKEN')
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
goldberry {
    githubRepository = "example/hello"
    githubWorkflow = "goldberry-native.yml"
    githubRef = "main"
    githubToken = providers.environmentVariable("GITHUB_TOKEN")
}
```

Each result includes `manifest.json` with its target, revision, executable
name and smoke status. Locally collected executables retain their mode and
record `skipped` for the smoke status. Hosted outputs include `smoke.log` and
record `passed`. A filesystem without POSIX permissions retains hosted Unix
executables in `payload.tar` for extraction on the destination. Windows
executables retain their `.exe` suffix. Hosted executable payloads may be up
to 512 MiB, with smoke logs up to 4 MiB.

The Unix worker writes one executable in a USTAR archive. The collector
accepts the two required zero blocks and up to 19 extra zero blocks used
by Python's `tarfile` to finish a 10 KiB record. It rejects extra files,
partial blocks and nonzero data after the executable.

## Use weaving in a library

Use the same `pluginManagement` repositories and apply
`dev.goldberry.application` in the library project. The ordinary `classes`
and `testClasses` tasks run catalogue weaving. Set `nativeImage` to include
model weaving in those lifecycles, or invoke `weaveModels` and
`weaveTestModels` directly. The weaver matches the plugin release and runs
on the project's Java toolchain.
[Ahead-of-time binding](../../book/src/ahead-of-time-binding.md#gradle)

**Groovy · `build.gradle`**

```groovy
plugins {
    id 'dev.goldberry.application' version '<goldberry-version>'
}

repositories {
    maven { url = uri('/path/to/goldberry-maven') }
    mavenCentral()
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

goldberry {
    nativeImage = true
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
plugins {
    id("dev.goldberry.application") version "<goldberry-version>"
}

repositories {
    maven { url = uri("/path/to/goldberry-maven") }
    mavenCentral()
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

goldberry {
    nativeImage = true
}
```

## Existing weave builds

`dev.goldberry.weave` remains available for existing builds. It keeps its
weaving behavior and leaves launch settings under the project's control,
including when Gradle's `application` plugin is present. The plugin release
selects the matching weaver.

To opt into the new application conventions, change to
`dev.goldberry.application` and declare Gradle's built-in `application`
plugin in the same project.
