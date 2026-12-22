# Goldberry Desktop Application

`dev.goldberry.application` builds modular Java desktop applications with
[Goldberry](https://goldberry.dev/). It selects the matching toolkit BOM
and platform libraries, generates widget catalogues and binds models when
building a native image. Application projects also apply Gradle's
`application` plugin. Libraries use the same Goldberry plugin ID.

## Check cross-compilation inputs

With GraalVM Community Edition 25 or newer, run
`./gradlew goldberryCrossCheck -Pgoldberry.targets=linux-aarch64` to
check the host. [Prepare target inputs](../../docs/snapshot/goldberry-gradle-plugin.md#prepare-cross-compilation-inputs)
with `./gradlew goldberryCrossPrepare -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"`.
Use the ZIP digest from a trusted nightly run. The plugin pulls one
catalog anonymously from GitHub Container Registry, selects the exact
installed CE release and retrieves only the requested foreign archives.
The [nightly producer](../../docs/cross-compilation.md#nightly-candidates)
discovers standard and Innovation releases from CE 25 onwards.
On Linux x64, [build the native control](../../docs/snapshot/goldberry-gradle-plugin.md#build-the-linux-x64-control)
with `./gradlew goldberryCrossCompile -Pgoldberry.targets=linux-x64 -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"`.
For a signed ZIP, also supply the trusted public key with
`-Pgoldberry.crossCatalogKey=<path-to-public-key.der>`.
With a trusted key and a published signed `stable` catalog, omit the pin
to [follow signed updates](../../docs/snapshot/goldberry-gradle-plugin.md#follow-signed-catalog-updates).
The plugin checks daily and revalidates offline selections. The nightly
candidate always needs an explicit digest.
Linux x64 can [target Linux ARM64](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64)
and Linux ARM64 can [target Linux x64](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64).
Both experimental directions require CE 25i6, a GNU cross compiler,
target glibc and zlib.
On Apple Silicon, use Mac CE 25i6, Apple Clang and LLVM LLD for
[Linux ARM64](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-arm64-on-apple-silicon),
[Linux x64 or both](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-linux-x64-on-apple-silicon).
Supply the corresponding [Linux sysroots](../linux-cross/README.md)
through `goldberry.linuxArm64Sysroot` and `goldberry.linuxX64Sysroot`.

The experimental [Windows x64 host](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64)
uses Windows CE 25i6 and LLVM to target both Linux architectures and
macOS ARM64. Start in an x64 Developer PowerShell. Prepare a
[sysroot](../linux-cross/README.md#build-for-linux-on-windows-x64) for each
Linux target. The macOS target uses Python and `ld64.lld.exe`.

Linux x64, Linux ARM64 and Apple Silicon can build [Windows x64](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
with `lld-link` and local Microsoft CRT and SDK archives. On a Mac,
install Apple Command Line Tools for the Windows link check.
Both Linux hosts can build [macOS ARM64](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
with Python 3.10+ and `ld64.lld`. These CE 25i6 experiments use
embedded linkage.

### Build several targets on Linux x64

After [setting up each target](../../docs/snapshot/goldberry-gradle-plugin.md#build-several-targets-together),
pass a comma-separated list. The plugin prepares one catalog and weaves
the application once.

```sh
./gradlew goldberryCrossCompile --continue \
    -Pgoldberry.targets=linux-x64,linux-aarch64,windows-x64,macos-aarch64 \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256" \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
```

Each successful target has its own `build/goldberry/cross/<target>/distribution/`
and adjacent `result.json`. Test each distribution on its destination.
On Linux ARM64, omit `linux-aarch64` from the list above and use
`nativeCompile` for the local build. The [manual E2E workflow](../cross/e2e/README.md)
compares a relocated Counter with a native build on each destination.

## Start with the counter

Use JDK 25 and the [counter project](src/test/fixtures/counter/README.md).
It includes Groovy and Kotlin build scripts, a KDL view, styles and a
test that clicks the button and checks the updated label.

For a version listed on the [Gradle Plugin Portal](https://plugins.gradle.org/),
replace `<version>` with that version. Gradle's default plugin repository
resolves the plugin. Maven Central supplies the application libraries.
The first Portal publication is pending. For development snapshots use
the [snapshot or local repositories](../../docs/snapshot/goldberry-gradle-plugin.md#set-up-the-counter-project)
in the example settings.

```kotlin
plugins {
    application
    id("dev.goldberry.application") version "<version>"
}

repositories { mavenCentral() }

dependencies { implementation("dev.goldberry:goldberry") }

application {
    mainModule = "com.example.hello"
    mainClass = "com.example.hello.Hello"
}
```

Run `./gradlew run` to open the counter or `./gradlew run --args=--smoke test`
to exercise it offscreen. Use `./gradlew distZip` for a JVM distribution.
With GraalVM for JDK 25 and a host linker, use `./gradlew nativeCompile`
for an executable. Run `./gradlew nativeVerify` with the host installer
tools to build and verify a package.

## Stage local native libraries

Declare a local file or directory in `goldberry.nativeLibraries`.
`goldberryStageNativeLibraries` writes the current platform's files
and descriptor under `build/goldberry/native-libraries`. Use
`GoldberryNativeLibraries.path("codec")` to find the declared entry.
See the [local library example](../../docs/snapshot/goldberry-gradle-plugin.md#load-a-local-native-library).

## Native task ownership

For a project that already uses GraalVM Native Build Tools, see
[native task ownership](../../docs/snapshot/goldberry-gradle-plugin.md#choose-the-native-task-owner).
The [compatibility fixture](src/test/fixtures/native-tools/) exercises
both compilers in separate projects with one Wrapper.

- [Application plugin guide](../../docs/snapshot/goldberry-gradle-plugin.md)
- [Source](src/main/java/dev/goldberry/gradle/application/)
- [License](../../LICENSE)
- [Publication and local verification](../../docs/releasing.md#gradle-plugin-publication)
