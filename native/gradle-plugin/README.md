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

## Configure the compiler

The `compiler` block is optional. GraalVM is the default and the only
supported compiler. For example, in `build.gradle.kts` you can set
Native Image arguments and choose destinations for a JVM ZIP.

```kotlin
goldberry {
    compiler {
        type = "graalvm"
        nativeImageArgs = listOf("-Ob")
        targets = listOf("linux-x64", "windows-x64")
    }
}
```

`nativeCompile` always builds for the current host. To build a native
executable for another platform, use a [matching runner](../../docs/snapshot/goldberry-gradle-plugin.md#configure-hosted-builds).
See [compiler settings](../../docs/snapshot/goldberry-gradle-plugin.md#optional-native-settings)
for linkage, resources and GraalVM selection. Keep `nativeLibraries`,
`packaging` and GitHub settings directly inside `goldberry`.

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
