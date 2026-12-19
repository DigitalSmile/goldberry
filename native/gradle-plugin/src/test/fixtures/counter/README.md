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

### Build in an Ubuntu guest

On Linux x64, [configure the worker and toolchain](../../../../../../docs/snapshot/goldberry-gradle-plugin.md#configure-the-host-once).
Import `dev.goldberry.gradle.application.guest.model.EmulationPolicy`
at the top of the build script. Add this block to the counter.

```kotlin
goldberry {
    execution {
        emulation.set(EmulationPolicy.ALLOW)
        smokeArgs.add("--smoke")
    }
}
```

With the repository and version configured, run either command.

```sh
./gradlew goldberryBuildLinuxX64
./gradlew goldberryBuildLinuxX64 -Pgoldberry.guestNative=true
```

Each command runs the JUnit test and packaged smoke check in the
guest. Look for `smoke=passed` in `result/reports/build.txt` under
the printed job directory. Run `result/distribution/bin/hello --smoke`
for the JVM build or `result/distribution/hello --smoke` for Native Image.

### Verify a publication

To verify a publication, run `run --args=--smoke test` for both build scripts
with a fresh `GRADLE_USER_HOME` for each. Set `goldberry.repository` to the
[rehearsal Maven repository](../../../../../../docs/releasing.md#rehearsing-locally)
or the Central snapshot repository URL for a snapshot. Omit the property
when using a numbered release from Maven Central.

To rehearse the Gradle Plugin Portal separately, add
`-Pgoldberry.pluginRepository=<portal-repository>`. This selects the
repository for the application marker and plugin JAR. The toolkit,
weaver and native classifiers still come from `goldberry.repository`.
By default the plugin uses that same repository.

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

Run `nativeDistribution --configuration-cache --build-cache --console=rich`
and repeat with `--console=plain`. Check that the second invocation reuses
the configuration, prints a new ID under `build/goldberry/logs/` and records
up-to-date work in plain text. Use `goldberryReplayBuild --build-id=<UUID>
--console=rich` with the first ID to inspect the original steps, times and
output sizes without rebuilding. Add `--info` to see every recorded sample.
[Log fields and replay](../../../../../../docs/snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs)

## Native distributions and packages

Run `nativeDistribution` and copy the target directory from
`build/native/nativeDistribution/` to a location outside the project.
Run the relocated `hello --smoke` with its working directory elsewhere.
Keep the executable and all companion directories together.

Both scripts set the counter's package identity and version. On Linux
with `dpkg-deb` and `dpkg-shlibdeps`, run `nativeVerify`. On x64, check the installed layout
in a fresh directory without modifying the system.

```sh
cd build/native/nativePackage/linux-x64
sha256sum --check com.example.counter.deb.sha256
root=$(mktemp -d)
dpkg-deb --extract com.example.counter.deb "$root"
"$root/usr/lib/com.example.counter/hello" --smoke
```

On Windows x64, put WiX 4 on `PATH` and run `gradlew.bat nativeVerify`.
The MSI is `build\native\nativePackage\windows-x64\com.example.counter.msi`.
On Apple Silicon run `./gradlew nativeVerify`. Open
`build/native/nativePackage/macos-aarch64/com.example.counter.dmg` and
copy `Counter.app` to a new directory. Run
`Counter.app/Contents/MacOS/hello --smoke` from that directory. Repeat
with the hybrid CSS settings to check bundle-relative asset lookup.

See the [package guide](../../../../../../docs/snapshot/goldberry-gradle-plugin.md#configure-native-installers)
for optional signing. The fixture defaults to unsigned development builds.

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

For packages use `goldberryPackageTargets` with the same workflow.
This dispatch selects `nativeVerify` and runs the smoke test against the
staged tree. In addition to the Unix tar or Windows executable, the worker returns
`files.zip` with companion files and the installer. The collector checks
both payloads and the smoke log before publishing each result under
`build/goldberry/packages/<target>/`. A local-only request skips dispatch
and records `skipped` for the smoke check.
