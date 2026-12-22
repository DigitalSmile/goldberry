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

To package all four destinations on one machine, run

```sh
./gradlew distZip -Pgoldberry.targets=linux-x64,linux-aarch64,windows-x64,macos-aarch64
```

Use one classifier for a smaller ZIP. This task compiles Java on the
host and packages prebuilt native libraries. Native Image compilation
and tests on the destinations are separate steps. The archive
contains the application, the selected classifiers, and Unix and Windows
launch scripts. Install JDK 25 on the destination and run the matching
script from `bin/`. The Unix launcher applies `-XstartOnFirstThread` when
it runs on macOS, regardless of the platform that built the archive.
See verification for the current status of destination launches.
[Verification](../verification.md#gradle-application-and-ide-plugin-acceptance)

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

Use `onlyOn` to restrict a library to particular platforms. Otherwise
each host needs a variant with one source and a relative `entryFile`.
`goldberryStageNativeLibraries` selects the current platform independently
of the distribution targets. It copies the selected inputs into
`build/goldberry/native-libraries` and writes `goldberry-native-libraries.tsv`.
Directory inputs keep their relative paths. A single file uses its
basename. Use distinct paths across libraries. Missing entries,
conflicting files and links outside the source directory fail staging.

To use an artifact instead of a local path, replace `from` with
`fromModule("com.acme:codec:2.4.1:linux-x64@zip")`. The plugin resolves
the classifier through the project's repositories. Use a ZIP or JAR
to preserve a directory layout. Other artifacts keep their basename.
For module artifacts, `include` patterns select files relative to the
root before `stripPrefix` removes a common directory. Each selected
file must be under that prefix.

Gradle's `run` and `test` tasks supply the staging directory automatically.
For a separate JVM launch, set `-Dgoldberry.native.root` to its absolute
path. Goldberry's `nativeRun` and `nativeDistribution` use the staged files
beside the executable. Move the whole directory together. A bare
`nativeCompile` output still needs those files. When GraalVM Native Build
Tools owns the native tasks, copy the staged contents beside its binary.
The helper throws `IOException` for an unknown name, incompatible descriptor
or missing required file.

## Prepare cross-compilation inputs

Run `goldberryCrossCheck` to check the local tools without downloading
anything. Select a GraalVM Community Edition JDK 25 or newer through
`goldberry.graalvmHome` or `GRAALVM_HOME`. Otherwise the check uses
the JDK running Gradle. An invalid selection fails without falling back.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64,macos-aarch64
```

The check runs the host's Java tools. For a native target or the other
Linux architecture on Linux, it links a small C program and inspects
the executable header. Apple Silicon and Windows x64 targeting Linux check the headers,
link inputs and resulting ELF for each requested architecture.
Both Linux hosts and Windows x64 targeting macOS ARM64 check the
Darwin options of `ld64.lld` and the Python version. For Windows x64
from Linux or Apple Silicon it checks `cp`, `lld-link` and the
[two Microsoft archives](#cross-compile-for-windows-x64). The Mac
also compiles and links a Windows probe. No foreign executable runs.

Copy the SHA-256 of `goldberry-toolchains.zip` from the summary of a
trusted **Nightly toolchain manifests** run into `CATALOG_SHA256`.
Use the ZIP digest shown in the summary. The registry also displays
a separate digest for its OCI manifest.

The catalog covers multiple CE releases. The plugin selects the installed
host's exact GraalVM version and checks the Java version and JDK, compiler
and SubstrateVM revisions for each target. If a release is missing, the
error lists the available versions. Set `GRAALVM_HOME` to another matching
installation or pin a catalog containing your release. Older single-release
catalog pins remain valid with the corresponding host compiler.

```sh
./gradlew goldberryCrossPrepare -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The plugin downloads the pinned catalog from
`ghcr.io/digitalsmile/goldberry-toolchains:sha256-<digest>` using anonymous
registry access. No Docker installation or GitHub credentials are needed.
To use a downloaded Actions artifact or a mirror, also set
`-Pgoldberry.crossCatalog=<path-or-https-url>`. Relative paths start at
the project directory. The same ZIP pin applies to every source.

Preparation checks the host and caches the verified
catalog and requested foreign CE archives under
`GRADLE_USER_HOME/caches/goldberry/toolchains/<sha256>/`. The host target
uses the installed JDK. Preparing just the Windows JDK on Linux works
without the Microsoft archives or LLD. Repeat with `--offline` to require local inputs.
On Windows x64, preparation can fetch the Unix inputs before you install
the target linkers or set up sysroots.
An offline miss names the cache entry to populate.

Read `manifest.json`, `abi.zip` and the selected release tag and local JDK or archive path in
`inputs.json` under `build/goldberry/cross/<target>/`.
Preparation ends before compiling or uploading an application.
For foreign executables, select [one or more destinations](#build-several-targets-together)
with `goldberryCrossCompile` or use a [configured runner](#configure-hosted-builds).

### Verify a signed catalog

To pin a signed ZIP, supply the ZIP digest and the signer's Ed25519 public
key in X.509 DER format. Get the key from a trusted source independent
of the download. The nightly catalog uses the candidate format and
cannot pass this check.

```sh
./gradlew goldberryCrossPrepare --offline -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.crossCatalog=approved/goldberry-toolchains.zip \
    -Pgoldberry.crossCatalogSha256="$SIGNED_ZIP_SHA256" \
    -Pgoldberry.crossCatalogKey=approved/public.der
```

The plugin checks the signature, expiry and evidence for the requested
direction and installed CE release on each invocation. A newer signed
catalog can withdraw a combination even if the requested build then
fails. The last accepted catalog for each public key lives under
`GRADLE_USER_HOME/goldberry/catalogs/`. Keep this directory when clearing
download caches. A new Gradle user home has no record of earlier
withdrawals. Use the current approved pin when setting up a machine.

### Follow signed catalog updates

Once the publisher has made a signed `stable` catalog available, you can
opt in by supplying just the trusted public key. Verify the key through
an independent channel and keep the DER file in a reviewed location.
For a project-wide choice, set `goldberry.crossCatalogKey=approved/public.der`
in `gradle.properties`. Relative paths start at the project directory.

```sh
./gradlew goldberryCrossPrepare -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.crossCatalogKey=approved/public.der
```

Use the same setting with `goldberryCrossCompile`. Omit both
`goldberry.crossCatalogSha256` and `goldberry.crossCatalog` to follow
`ghcr.io/digitalsmile/goldberry-toolchains:stable`. Custom sources
require a digest. A digest always selects a fixed ZIP.

The plugin checks for updates at task execution, once every 24 hours
or sooner if the catalog expires. Use `--refresh-dependencies` to
check immediately. All requested targets use the same verified ZIP.
The log shows its revision and SHA-256. Copy that digest into
`goldberry.crossCatalogSha256` and keep the public key setting to repeat
an approved build while the revision is current and valid.

With `--offline`, a moving selection requires a previously verified,
unexpired `stable` download for this key and cached target archives.
A temporary connection or service failure can reuse that download with
a warning. A missing tag, rejected credentials, bad signature, changed
payload or rollback stops the build. A newer explicit pin supersedes
the cached decision. Refresh online before following `stable` again.

### Build several targets together

On Linux x64, `goldberryCrossCompile` accepts any combination of the four
desktop targets. For example, to build all three foreign executables
with the same GraalVM CE 25i6 installation, set up the
[Linux ARM64 compiler](#cross-compile-for-linux-arm64), [Windows import libraries](#cross-compile-for-windows-x64)
and [Apple Silicon tools](#cross-compile-for-macos-arm64), then run

```sh
./gradlew goldberryCrossCompile --continue \
    -Pgoldberry.targets=linux-aarch64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

Add `linux-x64` to include a local control. Omit the Windows properties
when Windows is absent. The command-line list overrides `goldberry.targets`
in the build script. Repeated IDs select one build. On Linux ARM64,
use the [x64 cross compiler](#cross-compile-for-linux-x64) and the same
Windows and Mac inputs as on Linux x64. For all three foreign targets run

```sh
./gradlew goldberryCrossCompile --max-workers=1 \
    -Pgoldberry.targets=linux-x64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

Use `nativeCompile` for a Linux ARM64 executable on that host.
On Apple Silicon, combine
[Linux ARM64](#cross-compile-for-linux-arm64-on-apple-silicon),
[Linux x64](#cross-compile-for-linux-x64-on-apple-silicon) and
[Windows x64](#cross-compile-for-windows-x64) in any order. Supply
a sysroot for each selected Linux architecture and both Microsoft
archives if you select Windows. On [Windows x64](#cross-compile-on-windows-x64),
combine either or both Linux targets with macOS ARM64.

For all three foreign targets on Apple Silicon, run

```sh
./gradlew goldberryCrossCompile --max-workers=1 \
    -Pgoldberry.targets=windows-x64,linux-x64,linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$ARM64_SYSROOT" \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The plugin checks the selected tools and prepares one catalog snapshot.
All targets share the woven application and its resources. Each compiler
gets its own native libraries, reachability metadata and working directory.
Use embedded linkage without application-supplied `nativeLibraries`
whenever the list includes a foreign target.

For cross-built images, the desktop and Vector bindings create their
foreign call handles on the destination. This keeps the compiler's
calling convention out of the executable. Use the same toolkit version
for Java modules and native classifiers. In particular, the Media JAR
must register both 32-bit and 64-bit C `long` arguments for VPX when
you build for Windows and Unix.

The task names `goldberryCrossResourceMetadata`, `goldberryCrossNativeImage`
and `goldberryCrossCompile` now group the selected tasks. If a build script
reads a typed task output, append the target suffix `LinuxX64`,
`LinuxAarch64`, `WindowsX64` or `MacosAarch64`. For example, the
Windows distribution task is `goldberryCrossCompileWindowsX64`.
Include that target in `goldberry.targets` even when invoking it directly.

Gradle can run multiple Native Image processes at once. Use
`--max-workers=1` to run them serially on a memory-constrained builder.
With `--continue`, Gradle can finish independent targets after a compiler
or linker failure. The build still fails and a failed shared prerequisite
blocks every task that needs it.

For each successful target, move its entire
`build/goldberry/cross/<target>/distribution/` directory to the destination.
The adjacent `result.json` identifies the selected catalog, platform
manifest, ABI and executable by SHA-256. Check the current build's
target logs for failures. Other targets' files can remain from earlier
builds. A successful link still needs a run on the destination.

### Cross-compile on Windows x64

Use Windows x64 GraalVM Community Edition 25i6 (25.6.5.1) in an x64
Developer PowerShell with `cl.exe` on `PATH`. The Windows Native Image
driver checks the Visual C++ environment at startup. The experimental
Unix targets use LLVM for linking. Use `nativeCompile` for a Windows
executable.

| Target | Tools and inputs |
|---|---|
| `linux-x64` | Windows `tar.exe` (bsdtar), `clang.exe`, `ld.lld.exe`, `llvm-readelf.exe` and `goldberry.linuxX64Sysroot` |
| `linux-aarch64` | The same tools and `goldberry.linuxArm64Sysroot` |
| `macos-aarch64` | Python 3.10 or newer as `python.exe` and LLVM's Darwin linker `ld64.lld.exe` |

Put the selected tools on `PATH`. Each Linux sysroot needs glibc
headers and libraries, GCC startup objects and zlib for its CPU.
The [Windows sysroot helper](../../native/linux-cross/README.md#build-for-linux-on-windows-x64)
can prepare both directories without creating symbolic links.

Set `CATALOG_SHA256` to the [trusted candidate digest](#prepare-cross-compilation-inputs).
In the application project, select the targets and their input directories.
Omit both the target ID and its sysroot argument for an unwanted Linux build.

```powershell
$targets = @(
    '-Pgoldberry.targets=linux-x64,linux-aarch64,macos-aarch64'
    '-Pgoldberry.linuxX64Sysroot=C:\Goldberry SDKs\linux-x64'
    '-Pgoldberry.linuxArm64Sysroot=C:\Goldberry SDKs\linux-arm64'
)
.\gradlew.bat goldberryCrossCheck @targets
.\gradlew.bat goldberryCrossCompile --max-workers=1 @targets "-Pgoldberry.crossCatalogSha256=$env:CATALOG_SHA256"
```

Copy the [distribution](#build-several-targets-together) to each Unix
machine. The executable uses the application name without an added
`.exe`. Set its execute bit with `chmod +x` if the transfer did not
preserve it. Test the [macOS executable](#cross-compile-for-macos-arm64)
on an Apple Silicon Mac.

### Build the Linux x64 control

On a Linux x64 machine with the Goldberry plugin owning the native tasks,
build a reference executable with the installed GraalVM CE and host
compiler. Use a candidate pin or the signed catalog settings above.

```sh
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The task runs preparation, weaves the application and stages its resources
and native libraries. Move the entire `build/goldberry/cross/linux-x64/distribution/`
directory together. The adjacent `result.json` records the catalog,
manifest and executable digests. A `linked` result means the executable
passed the target format checks. Run your application tests separately.
For a native ARM64 control on Linux
ARM64 use `nativeCompile`.
The task never sends the application to a remote builder.

### Cross-compile for Linux ARM64 on Apple Silicon

On macOS ARM64, select the Mac GraalVM CE 25.6.5.1 JDK with
`GRAALVM_HOME`. Use embedded linkage and the Linux ARM64 classifier.
Application-supplied `nativeLibraries` are unsupported on this route.
Install Apple Command Line Tools, put LLVM's `ld.lld` and `llvm-readelf`
on `PATH` and select a Linux ARM64 sysroot containing glibc, GCC startup
objects and the zlib headers and shared library. Use a directory local
to the build machine. Relative paths resolve from the application project.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$SYSROOT"
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.linuxArm64Sysroot="$SYSROOT" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The check inspects the linked ELF without running it. It rejects headers
and library inputs from the Mac SDK. Preparing the target JDK with
`goldberryCrossPrepare` does not require this sysroot. The full build
repeats the check, uses the Linux JDK as data and compiles with a
private copy of the Mac JDK. Transfer the entire
`build/goldberry/cross/linux-aarch64/distribution/` to Linux ARM64
for testing. The adjacent `result.json` describes the linked file.

### Cross-compile for Linux x64 on Apple Silicon

Set `GRAALVM_HOME` to the Mac GraalVM CE 25.6.5.1 JDK. Install Apple
Command Line Tools and put LLVM's `ld.lld` and `llvm-readelf` on `PATH`.
Use embedded linkage without application-supplied `nativeLibraries`.
Set `X64_SYSROOT` to a Linux x86-64 sysroot with glibc, GCC startup
objects, zlib headers and shared libraries. The plugin resolves relative
paths from the application project.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT"
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The Mac compiler uses the Linux x64 JDK as data and selects the System V
x86-64 calling convention. Check `build/goldberry/cross/linux-x64/result.json`
for the loader, shared libraries and executable digest. Move the adjacent
`distribution/` directory to Linux x64 for testing.

To build both Linux executables, supply a sysroot for each architecture.
Gradle checks both before compiling the application. Preparing the JDKs
alone with `goldberryCrossPrepare` requires neither sysroot.

```sh
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64,linux-aarch64 \
    -Pgoldberry.linuxX64Sysroot="$X64_SYSROOT" \
    -Pgoldberry.linuxArm64Sysroot="$ARM64_SYSROOT" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

### Cross-compile for Linux ARM64

On Linux x64, use GraalVM Community Edition 25.6.5.1 (25i6), a GNU
`aarch64-linux-gnu-gcc` on `PATH` with its ARM64 glibc sysroot and
target zlib development files, plus `cp`, `tar` and `readelf`.
Use embedded linkage and the ARM64 Goldberry classifier. The experimental
route excludes application-supplied `nativeLibraries`, static linkage
and dynamic linkage. The ARM64 JDK is downloaded as data.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

Use the same pin with `--offline` once the catalog, target JDK and project
dependencies are cached. Leave target, CPU, compiler and ABI options to
the plugin. It builds with a private copy of the host JDK and checks the
generated C against the ARM64 measurements. No system JDK is modified.
The ARM64 image rebuilds on every invocation because the external
compiler and sysroot can change in place.

Move `build/goldberry/cross/linux-aarch64/distribution/` to the ARM64
machine. Inspect the interpreter, direct shared libraries and highest
glibc version referenced by the executable in the adjacent `result.json`.
The application's other libraries can impose additional requirements.
Run your tests on the destination. The hardware and page-size range
of this experimental route still need verification.

### Cross-compile for Linux x64

On Linux ARM64, select the installed Linux ARM64 GraalVM CE 25.6.5.1
JDK with `GRAALVM_HOME`. Put `x86_64-linux-gnu-gcc` on `PATH` with
the x64 glibc sysroot and target zlib. Install `cp`, `tar` and
`readelf` on the host. This experimental route has the same embedded
linkage and library restrictions as the ARM64 target.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-x64
./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The host determines which compiler runs. On ARM64 this command
uses the x64 CE archive as data. On x64 the same target selects the
native control. Check `host` and `target` in
`build/goldberry/cross/linux-x64/result.json` before comparing outputs.
Move `distribution/` to an x64 Linux system and test it there. A signed
approval for the opposite direction cannot authorize this route.

### Cross-compile for Windows x64

On Linux x64, Linux ARM64 or Apple Silicon, set `GRAALVM_HOME` to the host's
GraalVM CE 25.6.5.1 (25i6) JDK. Use embedded linkage without
application-supplied `nativeLibraries`. Put `cp` and LLVM's `lld-link`
on `PATH`. On macOS, install Apple Command Line Tools for `xcrun`
and Clang. A case-insensitive APFS build directory works. LLVM 21.1.8
was tested.

Set `CRT` and `SDK` to the downloaded [Visual Studio 2022 x64 CRT VSIX](https://download.visualstudio.microsoft.com/download/pr/67cf767c-5e71-47c2-a54a-cd5631e28942/9135b03c0df53c7a0aa9bef7230a1c2ff4263a0ee7baa7e419d034f484f6bb56/Microsoft.VC.14.44.17.14.CRT.x64.Store.base.vsix)
and [Windows SDK x64 NuGet package 10.0.26100.9457](https://api.nuget.org/v3-flatcontainer/microsoft.windows.sdk.cpp.x64/10.0.26100.9457/microsoft.windows.sdk.cpp.x64.10.0.26100.9457.nupkg).
The plugin checks their SHA-256 digests and extracts import libraries
into its private build directory. Keep these archives local.

```sh
./gradlew goldberryCrossCompile -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

To check just the tools and libraries, replace `goldberryCrossCompile`
with `goldberryCrossCheck`. On Apple Silicon, Clang produces a small
x86-64 COFF object and LLD links it against the Microsoft imports.
`goldberryCrossPrepare` can fetch the Windows JDK without these tools
or archives.

The build uses the Windows JDK as data, checks the application's COFF
object, links on the host and inspects the PE executable. Applications
requiring additional native imports can fail these checks. A signed
catalog must authorize the selected host and target together. Move
`build/goldberry/cross/windows-x64/distribution/` to a Windows x64
machine with the x64 Visual C++ runtime. Run the application's `.exe`
there. The executable has no Authenticode signature.

### Cross-compile for macOS ARM64

For a [Windows x64 host](#cross-compile-on-windows-x64), use the
PowerShell instructions above. On Linux x64 or ARM64 use the host's
GraalVM CE 25i6 and the same embedded linkage
restrictions. Put Python 3.10 or newer (`python3`) and LLVM's
`ld64.lld` on `PATH`. This route uses the matching Apple Silicon JDK
and its measured ABI. No Apple SDK is required on Linux.

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=macos-aarch64
./gradlew goldberryCrossCompile -Pgoldberry.targets=macos-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The plugin checks the target providers and ARM64 code, links the
Mach-O executable and verifies its ad hoc signature. Move
`build/goldberry/cross/macos-aarch64/distribution/` to an Apple Silicon
Mac with macOS 14 or newer. Preserve the executable permission.
The output is a command-line executable. App bundling, Developer ID
signing and notarization are separate steps.

Both builds use a private copy of the host JDK. The adjacent
`result.json` records the executable name, SHA-256 and `linked` status.
Use `--offline` after caching the inputs. Test the staged files on
their target platform before distributing them.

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
model weaving before native compilation and keeps the JVM tasks.
Goldberry's host linkage, installer, native distribution and hosted collection
tasks require its own compiler. Other projects can keep that compiler.
For GraalVM tasks, stage the desktop libraries beside the executable.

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
