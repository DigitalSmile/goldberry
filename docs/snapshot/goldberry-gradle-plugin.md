# goldberry-gradle-plugin

Apply `dev.goldberry.application` to applications and libraries. The
plugin includes widget catalogue generation and ahead-of-time model
binding. Desktop applications also apply Gradle's built-in `application`
plugin for JVM launches, distributions and host executables.

The Maven artifact is `dev.goldberry:goldberry-gradle-plugin`.

> [!NOTE]
> JVM launches, portable distributions and host executable tasks are available
> from a development build. The local publication rehearsal stages the
> application plugin marker, the toolkit and the native classifiers in
> a Maven repository.
> The first Gradle Plugin Portal publication is pending.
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

For a numbered release listed on the Gradle Plugin Portal, Gradle's
default plugin repositories resolve `dev.goldberry.application`. If you
set `pluginManagement.repositories` explicitly, include
`gradlePluginPortal()`. Keep `mavenCentral()` in the project repositories
for the toolkit, native classifiers and build tools.

For a local build, use the isolated repository in `pluginManagement` to
resolve the plugin marker and in the project build for the libraries.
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

The plugin generates widget catalogues during `classes` and `testClasses`.
For applications, `nativeCompile` and `nativeImageMetadata` prepare a woven
application JAR automatically. Ordinary JVM builds bind models at run time.

Set `goldberry.nativeImage` to `true` to weave models during `classes` and
`testClasses` too. It defaults to `false`. For one build, pass
`-Pgoldberry.nativeImage=true`. An explicit DSL value takes precedence.
[Library setup](#use-weaving-in-a-library) ·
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

## Check a managed guest plan

Use `goldberryDoctor` to check the destinations and inputs for a local
guest build. It runs offline, reads the project Wrapper declaration and
reports the application task path, requested GraalVM release, CPU emulation
policy and runtime libraries for each selected target. It does not create
images, launch virtual machines, compile the app or resolve artifacts.
You can run the check without QEMU or Python. The application and its
distribution have no dependency on a VM worker.

**Groovy and Kotlin**

```kotlin
goldberry {
    toolchain {
        graalvmVersion.set("25.4.4.1.1")
    }
    targets {
        linuxX64()
        linuxArm64()
        windowsX64()
        macosArm64()
    }
    nativeLibraries {
        runtime("codec") {
            onlyOn("linux-x64", "linux-arm64")
            variants {
                linuxX64 {
                    from(layout.projectDirectory.dir("native/codec"))
                    entryFile.set("libcodec.so")
                }
                linuxArm64 {
                    fromGuestTask(":codec:installNative") {
                        include("lib/**")
                        stripPrefix("lib/")
                    }
                    entryFile.set("libcodec.so")
                }
            }
        }
    }
}
```

```sh
./gradlew goldberryDoctor --configuration-cache
./gradlew goldberryDoctor --targets=linux-arm64,windows-x64
./gradlew goldberryDoctorLinuxX64
```

Register each guest once. The filter accepts registered guest IDs
`linux-x64`, `linux-arm64`, `windows-x64` and `macos-arm64`. Without
registrations the doctor selects the current platform on Linux x64,
Linux ARM64 and Apple Silicon. Other hosts require explicit targets.
The `targets { ... }` block leaves the [distribution list](#packaging-settings)
and host tasks unchanged. Existing `-Pgoldberry.targets` values still use
classifier spellings such as `linux-aarch64`.

### Verify a host engine

`goldberryResolveGuestEngine` installs a worker for the machine running
Gradle. It leaves application dependencies unchanged and never starts a VM.
The task selects the package by host CPU and OS, independently of the
guest targets. Neither `goldberryDoctor` nor a normal application build
requests this installation.

To check a local archive, supply its path and a SHA-256 from a trusted
source. Relative paths start at the application project. The archive
must match the plugin's engine version, ABI and host.

```sh
./gradlew goldberryResolveGuestEngine --offline \
    -Pgoldberry.guestEngine.archive="$archive" \
    -Pgoldberry.guestEngine.sha256="$digest"
```

Omit both properties to use the release pinned by the plugin. Without
a published digest for the host, this fails before making a request.
The cache lives under
`$GRADLE_USER_HOME/caches/goldberry/guest-engines/<version>/<host>/<sha256>/`.
The task verifies the archive and installed files on reuse. For a damaged
entry, stop workers using that installation and move the affected digest
directory aside before resolving it again. Offline resolution needs
either the cached installation or the local archive and digest.

### Check a prebuilt macOS image

For a registered `macos-arm64` target, give the doctor the directory
of an existing VM. Relative paths start at the settings directory.

```sh
./gradlew goldberryDoctor --targets=macos-arm64 \
  -Pgoldberry.macos.image="$HOME/GoldberryGuest/vm"
```

The doctor checks that `disk.img`, `aux.img.trimmed`, `config.cpio` and
`machine-identifier.bin` are nonempty regular files. It rejects symbolic
links for those files. Keep the files from one restore together. The
check reads file metadata only and leaves boot compatibility unverified.

If the directory is absent or incomplete, the doctor warns about
installer size, Apple personalization and licensing. Preparing a fresh
image can require a multi-gigabyte download. Even with a local installer,
the restore tool contacts Apple for the VM's tickets. Review the
[terms for your macOS release](https://www.apple.com/legal/sla/) before
installing or running a guest, including when using a prebuilt image for
testing. The doctor never starts a restore.

### Check the guest toolchain and emulation policy

The default GraalVM request is `25.4.4.1.1`. The doctor shows the candidate
Native Build Tools version, archive name and expected SHA-256 for that
release. It reports an unpinned release if you choose another exact
GraalVM 25 version. It never downloads or verifies the archive.
CPU emulation defaults to `DENY`. To permit it on one
registered target, import
`dev.goldberry.gradle.application.guest.model.EmulationPolicy` at the top
of the build script and add the following inside `targets`.

```kotlin
named("linux-arm64") {
    execution { emulation.set(EmulationPolicy.ALLOW) }
}
```

Use `execution` directly inside `goldberry` for a common policy. Target
settings take precedence. On a Linux x64 host, the default worker uses
QEMU's Tiny Code Generator (TCG) for both Linux targets. Even an x64
guest needs `ALLOW` with that backend.

### Use KVM for a Linux x64 guest

With a KVM-enabled worker and read and write access to `/dev/kvm`,
select hardware acceleration for the x64 task. You can leave emulation
at `DENY`. Use the same option for the doctor and the build.

```sh
./gradlew goldberryDoctor --targets=linux-x64 -Pgoldberry.linux.accelerator=kvm
./gradlew goldberryBuildLinuxX64 -Pgoldberry.linux.accelerator=kvm
```

The doctor checks device access without booting a VM. The worker uses
KVM for provisioning and each build. A missing device, an older worker
or a failed KVM boot stops the operation, even if emulation is allowed.
You can reuse the verified x64 image across backends. The job's
`gradle.log` records the host, guest, selected backend and policy.
Use `-Pgoldberry.linux.accelerator=tcg` to select emulation explicitly.
The ARM64 task on this host always needs TCG.

Omit `nativeLibraries` for apps without custom libraries. A library requires
a variant for each selected guest unless `onlyOn` restricts it. Each variant
has one source and an `entryFile` relative to its normalized root. Use
`from` for a local file or directory inside the project,
`fromModule("com.acme:codec:2.4.1:linux-arm64@zip")` for a classifier artifact,
or `fromGuestTask` for an absolute task path. Both module and guest sources
accept include patterns and a prefix to remove after selection.
The doctor reports missing local files and Wrapper inputs. Invalid paths,
conflicting sources and missing required variants fail the check.
Guest producers remain pending even if a matching host task exists.

## Build in a Linux x64 guest

On Linux x64, `goldberryBuildLinuxX64` prepares a toolchain image,
boots a disposable Ubuntu VM and runs your project's Wrapper offline.
It runs `test` and packages a JVM application with `installDist` by
default. Add `-Pgoldberry.guestNative=true` to package a GraalVM
executable with `nativeDistribution`. Both modes return a directory
and test reports. The example below opts into the default CPU emulation.
You can also [use KVM](#use-kvm-for-a-linux-x64-guest).

In the counter's Groovy or Kotlin application build, import
`dev.goldberry.gradle.application.guest.model.EmulationPolicy` at the top
and add this block. The counter implements `--smoke` as a headless check.
Omit `smokeArgs` if your application has no self-check. The plugin then
runs the test task and checks the launcher without starting the app.

```kotlin
goldberry {
    targets { linuxX64() }
    execution {
        emulation.set(EmulationPolicy.ALLOW)
        smokeArgs.add("--smoke")
    }
}
```

### Configure the host once

Use an Ubuntu 26.04 x64 host with JDK 25, a trusted GraalVM Community
25.4.4.1.1 installation, `build-essential`, `zlib1g-dev`, `libarchive.so.13`,
GNU tar and `flock`. Use a current [verified worker](#verify-a-host-engine)
with the `GBA/3` agent. The first worker release is pending. Keep these
machine-specific settings in your private Gradle user home properties
or pass them with `-P`. Substitute your own paths and trusted checksum.

```properties
goldberry.guestEngine.archive=/path/to/goldberry-engine-linux-x64.tar.gz
goldberry.guestEngine.sha256=<trusted SHA-256>
goldberry.linux.graalvmHome=/path/to/graalvm
```

The GraalVM location falls back to `goldberry.graalvmHome`,
`GRAALVM_HOME` and the daemon's Java home, in that order. Use the
project Wrapper with its distribution checksum pinned. The recipe
needs a single cached installation matching the Wrapper distribution
in the active Gradle user home.

```sh
./gradlew goldberryBuildLinuxX64
./gradlew goldberryBuildLinuxX64 -Pgoldberry.guestNative=true
```

Use `:app:goldberryBuildLinuxX64` for an application in `:app`.
Run `goldberryPrepareLinuxX64` on its own to provision or verify the
disk without building the project. The worker verifies the pinned
[Ubuntu base](../../native/guest-engine/probe/README.md#prepare-a-linux-x64-cloud-image)
and installs the agent, compiler, GraalVM and Wrapper distribution.
The default cache is `$GRADLE_USER_HOME/caches/goldberry/images/linux-x64`.
Set `goldberry.linux.cache` to another private directory if needed.
In `--offline` mode, put the pinned `ubuntu-26.04-minimal-cloudimg-amd64.img`
there first and make the project's dependencies available locally.

An existing `goldberry.linux.image` points directly to a prepared
directory and bypasses provisioning. Alternatively, set
`goldberry.linux.tools` to a trusted local `toolchain.tar` to replace
host toolchain assembly. Keep the base and its disks together and
private. Images made with older agents need fresh provisioning for
the automatic workflow.

### What the guest receives

Gradle stages the running plugin, the resolved Maven artifacts for the
application, tests, weaver and Linux libraries, and a local repository
with generated POMs. The guest has no network or host filesystem mount.
The plugin selects Gradle settings, project scripts, Wrapper files,
standard source trees, local runtime inputs, version catalogue, locks
and verification metadata. Use `execution.workspaceInputs.add("path")`
for additional inputs. User Gradle properties and host checkout paths
are excluded by default. A guest-only init script supplies the local
repository. The checkout's build files stay unchanged.

The repository mirrors Maven dependencies and platform constraints.
Builds requiring additional build plugins, custom Gradle variants,
or exact upstream POM signatures may need a custom workspace.
Goldberry must own `nativeDistribution` for the standard native build.
Use a custom task when Native Build Tools owns compilation.

Each invocation prints its own `build/goldberry/guests/linux-x64/<job>/`
directory. Keep `gradle.log` and the raw boot messages in `console.log`
private. After successful shutdown use `result/distribution/`,
`result/reports/build.txt` and any JUnit XML under `result/reports/junit/`.
The receipt in `result/report.txt` identifies the job. A failed guest
build never retries on the host.

### Check Linux library dependencies

Managed Linux builds check the staged application libraries
before guest tests use them. After shutdown it checks the files in the
returned distribution, including custom task outputs. Open
`linux-elf.txt` next to `gradle.log` for the relative paths, SHA-256
digests, loader settings, version requirements and the file or system
library selected for each direct ELF dependency. A script launcher
needs a shebang. Automatic Native Image builds require an ELF executable.

For example, if `libcodec.so` needs `libsupport.so.1`, include that exact
filename. An internal SONAME alone cannot supply the name on disk.
For adjacent libraries, link the importing library with
`-Wl,-rpath,'$ORIGIN'` in a shell. Use `$ORIGIN/lib` for a `lib`
subdirectory. Give each importer its own search path. The check uses
RUNPATH when present and otherwise RPATH. Empty entries, absolute
directories and paths outside the bundle fail the check.

The Ubuntu 26.04 profiles expect little-endian ELF64 files for the
selected CPU and its glibc loader. They allow the system C and math libraries, libdl, pthread,
realtime, resolver, libutil, libgcc_s, libstdc++ and zlib. Other direct
dependencies must travel with the application. The optional Goldberry
WebView sidecar lists extra desktop dependencies for you to verify on
machines using WebView. Numeric version ceilings are GLIBC 2.43,
GLIBCXX 3.4.35 and CXXABI 1.3.17.

The report covers loose ELF files. It cannot check libraries inside
JARs, names chosen at runtime or individual symbol definitions. Move
the distribution to a clean system and exercise the features that load
those libraries from another working directory.

### Use a custom guest task

Setting `execution.buildTask` replaces automatic packaging and dependency
staging. Supply the whole workspace, including any offline repositories.
The [managed counter](../../native/guest-engine/probe/README.md#run-the-managed-counter)
uses this option to compile its own C libraries and run a native test.

```kotlin
goldberry {
    execution {
        emulation.set(EmulationPolicy.ALLOW)
        workspaceInputs.addAll("gradlew", "gradle/wrapper", "settings.gradle", "app", "plugin.jar", "repo")
        buildTask.set("packageCounter")
        executable.set("counter")
    }
}
```

Select only trusted files and directories relative to the settings
directory. Include the executable Wrapper, its JAR and properties with
`distributionSha256Sum`, settings, scripts, sources and resources.
Include `gradle.properties` explicitly if needed. Review every selected
tree for private data. Git, Gradle state, the current build's project
output directories and common credential filenames are excluded.
For included builds and `buildSrc` select the scripts and source trees
individually to avoid copying generated files. Links and special files
fail staging. Each transferred tree is limited to 512 MiB and 16,384
entries including the job context or receipt. Target-specific inputs
add to the common list. Target-specific task and executable names override
the common values.

Set `buildTask` to a task name in the application project. The guest
invokes its absolute path through the Wrapper. Have this task depend on
compilation, native tests and your packaged smoke check. It must produce
two nonempty directories under `goldberry-guest-result` at the settings
root. Put the runnable application under `distribution/` and test evidence
under `reports/`. The `executable` path is relative to `distribution/`
and defaults to the application name. Leave `report.txt` to the agent.

## Build in a Linux ARM64 guest

On Linux x64, run `goldberryBuildLinuxArm64` with a
[custom guest task](#use-a-custom-guest-task) and an explicit offline
workspace. For example, the [ARM64 counter](../../native/guest-engine/probe/README.md#build-the-counter-for-linux-arm64)
uses the following settings with its `packageCounter` task. Import
`dev.goldberry.gradle.application.guest.model.EmulationPolicy` in the
application build.

```kotlin
goldberry {
    targets { linuxArm64() }
    execution {
        emulation.set(EmulationPolicy.ALLOW)
        workspaceInputs.addAll("gradlew", "gradle/wrapper", "settings.gradle", "app", "plugin.jar", "repo")
        buildTask.set("packageCounter")
        executable.set("counter")
    }
}
```

Use a Linux x64 worker archive with ARM64 guest support. Follow the
[tool preparation steps](../../native/guest-engine/probe/README.md#build-the-counter-for-linux-arm64)
to obtain a private cache containing `Image` and a trusted ARM64 compiler
archive. In addition to the host worker path and checksum, set these
properties in your private Gradle user home or pass them with `-P`.

```properties
goldberry.linuxArm64.cache=/path/to/ubuntu-arm64
goldberry.linuxArm64.tools=/path/to/ubuntu-arm64/<digest>/toolchain.tar
```

Run `goldberryPrepareLinuxArm64` to prepare or reuse the disk.
`goldberryBuildLinuxArm64` runs preparation as a dependency. You can
point `goldberry.linuxArm64.image` at an existing prepared directory
instead. Keep its kernel and backing image in the parent directory.
Each invocation uses a disposable disk snapshot and a separate output
directory under `build/goldberry/guests/linux-arm64/`.

Declare library variants with `linuxArm64`. Use `linux-arm64` in the
guest selector and `linux-aarch64` for published Goldberry classifiers.
Include ARM64 dependencies in your offline workspace. Automatic Maven
staging and `-Pgoldberry.guestNative=true` packaging are available
only for Linux x64. For ARM64 your task owns compilation, tests and
packaging. Review the [Linux library checks](#check-linux-library-dependencies)
before distributing the result.

## Load a local native library

Suppose `native/linux-x64` contains `libcodec.so` and `libsupport.so`.
Declare the directory and identify the library that Java opens.

```kotlin
goldberry {
    nativeLibraries {
        runtime("codec") {
            onlyOn("linux-x64")
            variants {
                linuxX64 {
                    from("native/linux-x64")
                    entryFile.set("libcodec.so")
                }
            }
        }
    }
}
```

In the application, resolve the logical name and pass the returned
absolute path to the Java foreign function API.

```java
import dev.goldberry.platform.GoldberryNativeLibraries;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;

class Codec {
    static SymbolLookup open(Arena arena) throws IOException {
        var entry = GoldberryNativeLibraries.path("codec");
        return SymbolLookup.libraryLookup(entry, arena);
    }
}
```

Keep the arena alive for as long as the application needs the symbols.
Configure native access for the calling module and supply the Native
Image metadata for its foreign calls. The platform loader must be able
to locate the supporting library. On Linux the primary library can
use a runpath of `$ORIGIN` for a sibling.

`goldberryStageNativeLibraries` selects the current platform independently
of the guest matrix. It copies the selected inputs into
`build/goldberry/native-libraries` and writes `goldberry-native-libraries.tsv`.
Directory inputs keep their relative paths. A single file uses its
basename. Use distinct paths across libraries. Missing entries,
conflicting files and links outside the source directory fail staging.

`fromModule` resolves one classifier through the project's repositories.
Use a ZIP or JAR to preserve a directory layout. Other artifacts keep
their basename. A managed guest resolves modules offline from the staged
repository. `fromGuestTask` runs only in the selected guest application.
Declare a single output file or directory on the producer. Use a `Sync`
task to gather multiple outputs if necessary. For both sources, `include`
patterns select files relative to the root before `stripPrefix` removes
a common directory. Each selected file must be under that prefix.

Gradle's `run` and `test` tasks supply the staging directory automatically.
For a separate JVM launch, set `-Dgoldberry.native.root` to its absolute
path. Goldberry's `nativeRun` and `nativeDistribution` use the staged files
beside the executable. Move the whole directory together. A bare
`nativeCompile` output still needs those files. When GraalVM Native Build
Tools owns the native tasks, copy the staged contents beside its binary.
The helper throws `IOException` for an unknown name, incompatible descriptor
or missing required file.

## Native builds

The host executable tasks build the application for the current OS and CPU.
[Host native verification](../verification.md#gradle-application-and-ide-plugin-acceptance)

### Choose the native task owner

For the host builds and packaging settings below, apply `application` and
`dev.goldberry.application` as shown in the counter. Goldberry owns
`nativeCompile` and `nativeRun` by default.

If your application already uses GraalVM Native Build Tools, the experimental
integration requires version `1.1.21`. Apply it **before** Goldberry so
the two plugins do not register the same tasks. With the Goldberry version
configured in settings, use this order in either Gradle DSL.

```kotlin
plugins {
    id("application")
    id("org.graalvm.buildtools.native") version "1.1.21"
    id("dev.goldberry.application")
}
```

In that project GraalVM owns native compilation, execution and tests.
Configure binaries and launchers through `graalvmNative`. Goldberry adds
model weaving before native compilation and keeps the JVM and doctor tasks.
Goldberry's host linkage, installer, native distribution and hosted collection
tasks require its own compiler. Other projects can keep that compiler.
This setup alone does not launch a guest or stage desktop libraries for
GraalVM.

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
| `./gradlew nativeDistribution` | Stage the host executable and its companion files under `build/native/nativeDistribution/<target>/`. |
| `./gradlew nativePackage` | Build the host installer using `nativePackageDeb`, `nativePackageMsi` or `nativePackageDmg`. |
| `./gradlew nativeVerify` | Build and verify the installer, its SHA-256 checksum and any requested signature. |
| `./gradlew goldberryPackageTargets` | Collect runnable directories and verified installers for the selected targets under `build/goldberry/packages/`. |
| `./gradlew goldberryReplayBuild --build-id=<UUID>` | Replay the native steps recorded for an earlier build, grouped by target. |
| `./gradlew nativeImageMetadata` | Run the woven application with the GraalVM tracing agent. Pass application arguments with `--args`. Each run replaces the observations under `build/goldberry/native-metadata/`. |
| `./gradlew goldberryBuildTargets` | Build and collect executables for the selected targets under `build/goldberry/targets/`. The current host builds locally when selected. Other targets use the configured workflow. |

The host `nativeCompile` and `nativeRun` tasks use the current machine's
target. Match GraalVM and the linker to that host.
[Native Image prerequisites](https://www.graalvm.org/jdk25/reference-manual/native-image/#prerequisites)

### Stage a runnable directory

Run `./gradlew nativeDistribution` on the host with GraalVM for JDK 25.
Copy the entire target directory to a new location. For the Linux x64
counter, run `build/native/nativeDistribution/linux-x64/hello --smoke`.
No installer metadata is required. The executable keeps its Gradle
application name, including the `.exe` suffix on Windows.

- Dynamic builds include `goldberry-libs/` with the selected libraries,
  layouts and notices. Static builds include the archive's `notices/`
  without the link inputs.
- External and hybrid builds include `resources/` with the paths used by
  the application. An edit to an existing external stylesheet restages the
  distribution without relinking the image.
- The plugin leaves compiler intermediates and build logs outside this
  directory. Keep user preferences and edits outside the installation.

### Configure native installers

Use a stable identifier such as `com.example.counter` for upgrades.
Set the publisher and the application's own version. The menu name defaults
to the Gradle application name. Both scripts below set the default formats
explicitly. You can omit any of the three platform blocks.

**Groovy · `build.gradle`**

```groovy
goldberry {
    packaging {
        name = 'Counter'
        identifier = 'com.example.counter'
        version = '1.2.0'
        vendor = 'Example Software'
        linux { formats = ['deb'] }
        windows { formats = ['msi'] }
        macos { formats = ['dmg'] }
    }
}
```

**Kotlin · `build.gradle.kts`**

```kotlin
goldberry {
    packaging {
        name = "Counter"
        identifier = "com.example.counter"
        version = "1.2.0"
        vendor = "Example Software"
        linux { formats = listOf("deb") }
        windows { formats = listOf("msi") }
        macos { formats = listOf("dmg") }
    }
}
```

Run `./gradlew nativeVerify` on the destination OS. The plugin chooses
the host format, builds from `nativeDistribution`, and writes the installer
and checksum under `build/native/nativePackage/<target>/`. To inspect an
existing package against the current staging inputs, exclude the format
task, for example `./gradlew nativeVerify -x nativePackageMsi` on Windows.
The checks leave installation and application launch to the user.

Development builds default to unsigned packages. Configure signing only
on a trusted builder. Keep private keys, passwords and tokens outside
Gradle properties, arguments and the source tree.

### Build a Windows installer

On Windows x64, put the WiX 4 CLI (`wix`) on `PATH`. Use a three-part
numeric version up to `255.255.65535`. Run `gradlew.bat nativeVerify`.
The counter produces `com.example.counter.msi` and its checksum. The
installer places the executable and companion files together under
64-bit Program Files in a directory named for the identifier. The Start
menu shortcut uses the display name. Set `packaging.icon` to an ICO file
for the shortcut and installed application listing.

To sign the executable, private DLLs and MSI, put SignTool and Windows
PowerShell on `PATH`. Set these properties inside `packaging.windows`
in either DSL. Supply the signing certificate's 40-digit hexadecimal
thumbprint from the Windows certificate store and a public RFC 3161
timestamp URL without credentials or query parameters.

```kotlin
signing = true
signingKey = providers.environmentVariable("COUNTER_WINDOWS_THUMBPRINT")
timestampUrl = providers.environmentVariable("COUNTER_TIMESTAMP_URL")
```

The plugin signs copies of the native files with SHA-256 before building
the MSI. Verification decompiles the MSI with WiX and checks the package
identity, shortcut, directory tree and file contents. Signed builds
also check trust, timestamps and the selected signer.

### Build a macOS disk image

On an Apple Silicon Mac, run `./gradlew nativeVerify` with `hdiutil`.
Use a numeric version with up to three components. The counter's
`com.example.counter.dmg` contains `Counter.app`. Drag the application
to Applications to install it. Set `packaging.icon` to an ICNS file for
the bundle. Verification mounts the disk image read-only, compares the
application with its staged inputs, and detaches the image.

The bundle keeps the executable in `Contents/MacOS`, private dynamic
libraries in `Contents/Frameworks` and external assets, layout tables and
notices in `Contents/Resources`. Keep the bundle intact when moving it.
For camera or microphone features, provide a specific user-facing reason
in `macos.cameraUsageDescription` or `macos.microphoneUsageDescription`.
These settings add the corresponding privacy descriptions and enable the
matching entitlements for signed builds.

For Developer ID signing, choose `nativeLinkage = "dynamic"` or
`"static"` in `goldberry`. This lets the plugin sign each private library
before signing the application with Hardened Runtime and JIT access.
Put these settings inside `packaging.macos` in either DSL.

```kotlin
signing = true
signingKey = providers.environmentVariable("COUNTER_DEVELOPER_ID")
notaryProfile = providers.environmentVariable("COUNTER_NOTARY_PROFILE")
```

Use the Developer ID Application certificate's 40-digit hexadecimal
fingerprint and the name of an existing `notarytool` keychain profile.
**Signing enables notarization by default.** The plugin sends the signed
DMG to Apple, waits for acceptance, staples and validates the ticket and
checks Gatekeeper acceptance. Set `notarization = false` to sign locally
without submitting the image.

### Build a Debian package

Use a Linux x64 or AArch64 host with `dpkg-deb` and `dpkg-shlibdeps`
on `PATH` (Debian packages `dpkg` and `dpkg-dev`). Use a lowercase Debian
package identifier. Run `./gradlew nativeVerify`. The plugin writes
`com.example.counter.deb` and
`com.example.counter.deb.sha256` under `build/native/nativePackage/<target>/`.
It installs the staged tree under `/usr/lib/com.example.counter/` and a
desktop entry under `/usr/share/applications/`. Build on the oldest system
you support. The plugin inspects the executable and adjacent libraries for
system dependencies. The optional WebView engine remains separate.
For a menu icon, set
`icon = layout.projectDirectory.file("src/main/packaging/icon.png")` in
`packaging`. The PNG installs under `/usr/share/pixmaps/`.

Verification checks the checksum and reproduces the package from the
staged directory and installer settings using the same host tool. It
compares the whole archive, including permissions and metadata. Use
`./gradlew nativeVerify -x nativePackageDeb` to check existing package
files without letting Gradle regenerate them. The task leaves the host
package database untouched. Test the application on its destination OS.

Development packages are unsigned by default. For a detached OpenPGP
signature, add these settings to the `linux` block in either DSL.

```kotlin
signing = true
signingKey = providers.environmentVariable("COUNTER_SIGNING_FINGERPRINT")
```

Supply the full public fingerprint. Install GnuPG on the signing host
and unlock the private key through its agent before building. Keep keys
and passphrases out of the project. Each signed build creates and checks
`com.example.counter.deb.asc` before making the output directory available.
Missing credentials or a mismatched signature fail the build. Distribute
the signature alongside the DEB and share the public fingerprint separately.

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

### Read and replay native build logs

Each application project gets a fresh build ID on every native invocation,
including configuration cache reuse. Gradle prints a summary and log
location for each target. Open
`build/goldberry/logs/<build-id>/<target>/build.log` for the steps and
compiler diagnostics. The summary lists the paths and byte sizes of
outputs reported in this invocation. The same path appears once, even
when both packaging and verification reported it. A failed or cancelled
target omits the output list. Restored and up-to-date steps can have no
new file measurements.

Use `--console=rich` for nested steps, status icons, elapsed times and
progress bars. A bar with dots means the total is unknown. Use `--info`
to see every recorded progress sample, successful process exits and live
compiler diagnostics. The plugin also uses this layout for `--console=verbose`
and `--console=colored`. Set `NO_COLOR` to omit the plugin's colors.
Use `--console=plain` in CI. The plugin keeps plain lines in Gradle's
automatic mode too.

Keep credentials out of `nativeImageArgs`. Gradle can print the command
before the tool starts, so the plugin rejects arguments
that contain recognizable credentials, signed URLs or control characters.

To compare a previous run with the current one, copy the UUID from its
log path and run the replay task in the same application project.

```sh
./gradlew goldberryReplayBuild --build-id=12345678-1234-1234-1234-123456789abc --console=rich
```

Replay reads the saved events without launching the compiler, signing
tools or hosted workflow. You can replay a plain build in rich mode or
vice versa. The times and sizes refer to the original build. Replay
doesn't recheck the files. Preserve the logs before running `clean`.

For a build monitor, read `events.jsonl` beside the text log. Each line
contains a schema version, build ID, target, task path, step and parent IDs,
sequence number, timestamp, elapsed milliseconds, level, status and message.
Sequence numbers start at one for each target. Use this order for replay
even if Gradle groups overlapping console messages differently. Match a
step by task path and step ID. Signing, notarization and hosted operations
have parent IDs.

- Use `completed`, `total` and `unit` for phases, files, modules and
  downloaded bytes. A null total means the amount is unknown. A completed
  transfer still needs integrity checks.
- Compiler events include `javaVersion`, phase counts and the process
  `exitCode`. Installer steps can report several `tool` and `exitCode`
  pairs. A tool that could not start has a diagnostic without an exit
  code. The report omits installer command lines and raw output.
- The `native-smoke` child of collection checks the hosted smoke result
  for the target and revision. Local collection records `skipped`.
  Run `nativeRun --args=--smoke` separately for the local counter.
- When present, `output` is relative to the project's build directory.
  Check the verification or collection result before using a package
  from that run.

A step emits `started`, optional `progress` records and a terminal status
of `success`, `failed`, `cancelled`, `skipped`, `up-to-date` or `cached`.
For example, after editing an external stylesheet you can see resource
staging succeed and `nativeCompile` stay up to date. The `cache` field
on archive download events describes the ZIP cache. The `cached`
task status means Gradle restored the task's outputs.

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

Both commands contribute to the [native build log](#read-and-replay-native-build-logs).
Gradle can reuse verified task outputs without reading a ZIP again.
The new log records that outcome. Neither command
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

### Collect native packages

Use the [package settings](#configure-native-installers) and the current
[counter workflow](../../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml).
Run `./gradlew goldberryPackageTargets -Pgoldberry.targets=windows-x64,macos-aarch64,linux-x64`.
The same revision and checkout rules apply. Each selected host needs
access to the requested native archive for dynamic or static linkage.
The example workflow builds unsigned packages. Build signed MSIs and
signed or notarized DMGs on their respective hosts. The collector rejects
remote requests for those options before dispatch. Signed DEBs need a
protected signing environment on the worker and the matching public key
on the collector. The plugin sends no signing credentials to the runner.

Each completed target has a `distribution/`, a `package/` and a
`manifest.json` under `build/goldberry/packages/<target>/`. Hosted workers
run `nativeVerify` and smoke-test the staged executable. The collector
checks the target, commit, smoke result and SHA-256 digests of the Windows
executable or Unix tar, companion ZIP and smoke log. It checks paths and the
installer checksum and verifies a requested OpenPGP signature. That signature
covers the DEB. The runnable tree and smoke report rely on the trusted
workflow. On a filesystem without POSIX permissions, extract
`distribution/payload.tar` in the distribution directory on Linux or macOS.

## Use weaving in a library

Use the same `pluginManagement` repositories and apply
`dev.goldberry.application` in the library project. Leave out Gradle's
`application` plugin. Set the library's Java toolchain and Goldberry
dependency version explicitly. The plugin runs the matching weaver on
that toolchain.

The examples below enable model weaving for a library that ships
models for a native image. For a library that only declares `@Markup` widgets,
omit the `goldberry` block. To weave models on demand, run
`weaveModels` or `weaveTestModels`.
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

dependencies {
    implementation 'dev.goldberry:goldberry:<goldberry-version>'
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

dependencies {
    implementation("dev.goldberry:goldberry:<goldberry-version>")
}

goldberry {
    nativeImage = true
}
```
