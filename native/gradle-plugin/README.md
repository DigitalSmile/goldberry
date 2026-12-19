# Goldberry Desktop Application

`dev.goldberry.application` builds modular Java desktop applications with
[Goldberry](https://goldberry.dev/). It selects the matching toolkit BOM
and platform libraries, generates widget catalogues and binds models when
building a native image. Application projects also apply Gradle's
`application` plugin. Libraries use the same Goldberry plugin ID.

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

## Check a guest plan

In a development build, register guest targets with
`goldberry { targets { linuxX64() } }` and run
`./gradlew goldberryDoctor --targets=linux-x64`. The
[doctor](../../docs/snapshot/goldberry-gradle-plugin.md#check-a-managed-guest-plan)
checks the project's Wrapper and selected runtime library declarations
offline. On Linux x64, [`goldberryBuildLinuxX64`](../../docs/snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest)
prepares an Ubuntu disk, stages the plugin and Maven dependencies and
uses the project's Wrapper offline. The default runs tests and packages
the JVM application. Add `-Pgoldberry.guestNative=true` for Native Image.
Both Linux targets use TCG and require `EmulationPolicy.ALLOW` by default.
For x64 guests, [select KVM](../../docs/snapshot/goldberry-gradle-plugin.md#use-kvm-for-a-linux-x64-guest)
with `-Pgoldberry.linux.accelerator=kvm` to keep emulation disabled.
The task checks declared libraries before guest tests and inspects the
returned files. See [Linux dependencies](../../docs/snapshot/goldberry-gradle-plugin.md#check-linux-library-dependencies)
for the supported loader paths and the per-job `linux-elf.txt` report.
The [managed counter](../guest-engine/probe/README.md#run-the-managed-counter)
shows how to supply a custom guest task instead.
On Linux x64, [`goldberryBuildLinuxArm64`](../../docs/snapshot/goldberry-gradle-plugin.md#build-in-a-linux-arm64-guest)
uses a custom task and the ARM64 toolchain in a separate Ubuntu image.
See [progress](../../docs/gradle-plugin-progress.md#managed-guest-builds).

For a project that already uses GraalVM Native Build Tools, see
[native task ownership](../../docs/snapshot/goldberry-gradle-plugin.md#choose-the-native-task-owner).
The [compatibility fixture](src/test/fixtures/native-tools/) exercises
both compilers in separate projects with one Wrapper.
To [verify a host worker](../../docs/snapshot/goldberry-gradle-plugin.md#verify-a-host-engine)
run `goldberryResolveGuestEngine`. Until the first release pins are
available, use a [local archive and trusted checksum](../guest-engine/README.md#verify-a-release-archive).
This task installs files only. Ordinary plugin use needs no QEMU, Python
or worker. The application has no guest engine dependency.

- [Application plugin guide](../../docs/snapshot/goldberry-gradle-plugin.md)
- [Source](src/main/java/dev/goldberry/gradle/application/)
- [License](../../LICENSE)
- [Publication and local verification](../../docs/releasing.md#gradle-plugin-publication)
