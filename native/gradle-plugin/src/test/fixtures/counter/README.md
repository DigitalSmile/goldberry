# Goldberry counter

Copy `src`, `gradle.properties` and either the Groovy or Kotlin build and
settings scripts into a fresh project. Copy the toolkit's Gradle wrapper
(`gradlew`, `gradlew.bat` and `gradle/wrapper/`) beside them. Supply the version
of Goldberry that provides `dev.goldberry.application` and, for a local
repository, its path.

```sh
./gradlew -Pgoldberry.version=<version> -Pgoldberry.repository=<repository> run
```

Use `run --args=--smoke` to render offscreen and check that the packaged
stylesheet paints the counter and its KDL button updates the bound label.
The `test` task runs the same check in JUnit. On Windows use `gradlew.bat`.

To verify a publication, run `run --args=--smoke test` for both build scripts
with a fresh `GRADLE_USER_HOME` for each. Set `goldberry.repository` to the
[rehearsal Maven repository](../../../../../../docs/releasing.md#rehearsing-locally)
or the Central snapshot repository URL for a snapshot. Omit the property
when using a numbered release from Maven Central.

With GraalVM for JDK 25 and the platform compiler installed, use
`nativeRun --args=--smoke` to run the offscreen check in a host executable.
The `native/` overlay is for the published-artifact integration test. It
checks the woven classes and runtime registrations in an executable built
from the same project sources.

For the [static host check](../../../../../../docs/snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable),
add `goldberry { nativeLinkage = "static" }` to either build script.
For a snapshot, pass `-Pgoldberry.nativeArchives=<directory>` and
`-Pgoldberry.nativeChecksums=<trusted-file>` alongside the usual version
and repository. Run `nativeRun --args=--smoke`, copy only the executable to
another directory and repeat the smoke check from a different working
directory. On Linux set `TMPDIR=/dev/null` and pass `-Djava.io.tmpdir=/dev/null`
before `--smoke` to check that the counter works without extraction.

For a [hybrid build](../../../../../../docs/snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live),
add `resources { mode = "hybrid"; external = ["**/hello.css"] }` to the
Groovy `goldberry` block. In Kotlin use `listOf("**/hello.css")` for the
list. Copy `resources/` alongside the executable and repeat the smoke
check. Edit a comment in the source CSS, then run `nativeCompile` again.
`goldberryStageNativeResources` should replace the CSS and `nativeCompile`
should be up to date. The KDL stays in the image.

## Hosted executables

Copy [goldberry-native.yml](.github/workflows/goldberry-native.yml) into
`.github/workflows/` on the consumer repository's default branch. For this
counter, commit `goldberry.version` in the consumer's `gradle.properties`
with a version the runner can resolve. If using a repository other than Maven
Central, configure a `goldberry.repository` address reachable from the runners.

The workflow checks out the requested commit and selects a runner for each
target. It runs `nativeCompile` and then checks for the counter's offscreen
smoke result. If you use the workflow with another app, set `APPLICATION_NAME`
to its Gradle application name and adapt the smoke arguments and assertion.
Successful artifacts include the executable, smoke log and build manifest.
