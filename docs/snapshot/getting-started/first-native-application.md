# Your first native application

Build the counter as one host executable. The Gradle plugin generates
the widget catalogue, weaves the models, registers the KDL and CSS
resources and runs GraalVM Native Image.

## Before you start

Use Gradle 9.1.0 or newer and run its daemon on JDK 25 or newer. Install
GraalVM for JDK 25 and point `GRAALVM_HOME` at it. Install the platform
linker and C toolchain. Linux also needs the zlib development package.

```sh
sudo apt install build-essential zlib1g-dev        # Debian, Ubuntu
sudo dnf install gcc glibc-devel zlib-devel libstdc++-static  # Fedora
```

Keep the Java classes and resources from the first Java application.
Use the [application build script](../goldberry-gradle-plugin.md#configure-the-application)
for that same module and main class. Applying `dev.goldberry.application`
alongside `application` supplies the weaving and native tasks.

**Trace a run.** Exercise the counter, including **Press me** and **Reset**,
then close the window. Review the tracing agent's output under
`build/goldberry/native-metadata/`. Merge the entries your application
needs into
`src/main/resources/META-INF/native-image/com.example/hello/reachability-metadata.json`.
Each trace replaces the observations in the build directory.

```sh
./gradlew nativeImageMetadata
```

**Build and run.** The plugin weaves a copy of the application JAR for
Native Image. The regular JVM build keeps runtime binding.

```sh
./gradlew nativeCompile
./gradlew nativeRun
```

With the default linkage and resource placement, take
`build/native/nativeCompile/hello` (`hello.exe` on Windows) to a machine
with the same OS and CPU architecture. See [native builds](../goldberry-gradle-plugin.md#native-builds)
to configure extra resources or ship libraries separately.
