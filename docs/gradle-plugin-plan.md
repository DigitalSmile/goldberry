# goldberry-gradle-plugin plan

**Status** · JVM launches, portable distributions, host native tasks and
hosted collection are implemented in development. The publication rehearsal
stages both Gradle plugin markers with the matching toolkit. The counter runs
on Linux x64 from a portable ZIP with all four published classifier targets.
Live hosted runners and Central publication remain open.
[IDE plugin plan](ide-plugin-plan.md#0-make-a-standalone-gradle-application-work-first) · [Phase 3 verification](verification.md#phase-3-host-native-verification) · [Phase 4 verification](verification.md#phase-4-hosted-build-verification) · [Phase 5 verification](verification.md#phase-5-plugin-publication-verification)

## Proposed consumer contract

Use `goldberry-gradle-plugin` as the display and artifact name, with Maven
coordinates `dev.goldberry:goldberry-gradle-plugin`. Publish it from
`:native:gradle-plugin` in the existing Goldberry repository.
`dev.goldberry.application` is the single Goldberry plugin ID for new
application and library builds. It configures weaving in both. A desktop app
also applies Gradle's built-in `application` plugin to enable Goldberry's
launch and packaging conventions. Use Gradle's `application` block for
`mainModule`, `mainClass`, the application name and default JVM arguments.
Existing `dev.goldberry.weave` consumers keep their weave-only behavior,
including projects that already use Gradle's `application` plugin. Both
markers resolve the same implementation jar. Compile the plugin with JDK 25
and keep its Java 17 daemon bytecode target. Run the application and weaver
on JDK 25. [Plugin build](../native/gradle-plugin/build.gradle) · [Gradle Application plugin](https://docs.gradle.org/current/userguide/application_plugin.html) · [ADR-0785](snapshot/adr/0785-one-gradle-application-plugin-owns-desktop-launches.md)

Use the release selected in `plugins` for the weaver under both plugin IDs.
The normal application setup uses one optional `goldberry` setting,
`targets`, which defaults to the host. Use `-Pgoldberry.targets` as a
per-invocation override of the DSL list.

Document `nativeImage`, custom GraalVM inputs and hosted-build settings
as optional configuration in both DSLs. Use typed Gradle properties for
`targets`, `graalvmHome`, `nativeImageArgs`, `nativeResources`,
`githubRepository`, `githubWorkflow`, `githubRef` and `githubToken`.
Register the extension as the plugins are applied so Kotlin generates the
accessor. Preserve the existing `nativeImage` DSL precedence.
[Consumer guide and option defaults](snapshot/goldberry-gradle-plugin.md#goldberry-settings)

| Command | Result |
|---|---|
| `./gradlew run` or `./gradlew run --debug-jvm` | Launch or debug the modular JVM app with classifiers for the local host. |
| `./gradlew distZip` | Assemble a single JVM ZIP for the build-file targets or the host by default. Override with `-Pgoldberry.targets=linux-x64,windows-x64`. |
| `./gradlew nativeCompile` or `./gradlew nativeRun` | Build or build and launch the host executable using GraalVM for JDK 25 and the host linker. |
| `./gradlew nativeImageMetadata` | Trace application-specific reachability metadata into `build/goldberry/native-metadata/` for review. |
| `./gradlew goldberryBuildTargets -Pgoldberry.targets=windows-x64,macos-aarch64` | Collect one native executable per requested target under `build/goldberry/targets/<target>/`. Use a matching builder for each target. |

Use the published IDs `linux-x64`, `linux-aarch64`, `macos-aarch64` and
`windows-x64`. Validate the selector and report the supported IDs. JVM
classifiers and executable support have separate acceptance checks. Advertise
an executable target after a matching runner builds and runs the consumer.
[Published native artifacts](status.md#native-artifacts)

## 1. Register the marker and run the counter on the JVM

1. Register `dev.goldberry.application` in `native/gradle-plugin/build.gradle`.
   Share weave task registration and version lookup across both entry points.
   Register one `goldberry` extension and one set of weave tasks in each
   project. Set up the application conventions
   through `pluginManager.withPlugin("application", ...)` only from the
   canonical entry point so either declaration order works. Keep the existing
   weave marker pointed at the weave-only entry point. Update
   `PublishedModule.GradlePlugin`, `PublishedModules` and their tests to
   account for the canonical and compatibility markers in the same artifact.
   [Reacting to Gradle plugins](https://docs.gradle.org/current/userguide/implementing_gradle_plugins_binary.html#reacting_to_plugins)
2. Resolve `goldberry-weaver` at the packaged plugin release for both
   markers. Remove the `weaverVersion` DSL property and update the existing
   weave plugin tests to assert the resolved version. In application mode,
   put that release's BOM on the dependency graph and declare `goldberry` in
   the starter. Check the selected toolkit modules, classifiers and weaver
   for agreement. Name conflicting coordinates if a dependency declaration
   or resolution introduces version drift. Record the migration for builds
   that set the former override. [Staged breaking changes](snapshot/changelog-breaking-changes.md)
3. Configure the application toolchain and `run` lazily. Use the core
   `goldberry-natives:<version>:<target>` classifier and grant native access
   to `dev.goldberry.natives`. Add `-XstartOnFirstThread` on macOS, and preserve
   consumer-provided JVM arguments. An unsupported launch host gets an error
   naming its OS, architecture and the supported targets. [Native packaging](../book/src/native.md#the-natives-jar-is-a-module)
4. Make a standalone copy of the guide counter the functional test fixture
   and future wizard template. Include the checked Gradle wrapper, JPMS
   descriptor, annotated model and action, KDL, CSS and one offscreen test.
   Compile against the chosen artifact version. The current guide counter
   imports `dev.goldberry.bind.Actions`, and the current source places that
   annotation in `dev.goldberry.bind.runtime`. Resolve both plugin markers,
   the BOM, toolkit and weaver from a temporary Maven repository with the
   real classifier jars. Exercise marker resolution through
   `pluginManagement` in clean Groovy and Kotlin consumers. Cover the
   counter with both plugin declaration orders, a library using the canonical
   ID, and an existing application using the legacy weave ID.
   [Guide counter](../book/src/getting-started/first-java-application.md) · [Actions source](../core/src/main/java/dev/goldberry/bind/runtime/Actions.java) · [Gradle TestKit](https://docs.gradle.org/current/userguide/test_kit.html)

**Exit check** · A consumer using the wrapper on stock JDK 25 can run the
counter, apply its stylesheet and increment a value through the KDL action.
A canonical library build gets weaving, and a legacy application keeps its
existing launch configuration and weaving lifecycle. `help` and JVM tasks
configure successfully without GraalVM.

## 2. Add optional classifiers and portable JVM distributions

- Discover Media and Vector in the selected runtime dependency graph,
  including Media pulled in by Camera. Base discovery on a graph without
  plugin-added classifiers, then resolve only the corresponding
  `natives-<target>` classifiers for the task. Grant native access to the
  relevant modules, including HTML when present. Keep the litehtml classifier
  an explicit opt-in. A core-only build resolves only the core classifier.
  [Optional modules](../book/src/getting-started/installing.md#optional-modules) · [Staged litehtml installation](snapshot/README.md#next-batch)
- Give the Gradle application distribution its own lazy dependency view.
  Build its `lib/` contents and launcher paths from that view so every
  selected classifier is reachable at runtime. Apply the first-thread flag
  in the Unix launcher when the destination is macOS. Check that the
  generated Unix and Windows launchers
  carry the consumer's JVM arguments and use the declared module entry point.
  Check `distZip`, `distTar` and `installDist` against the same target list.
  The local `run` dependency view continues to use the host target.
- Unit-test target aliases, validation, classifier coordinates and JVM flags.
  Use TestKit for published core-only, Camera and Vector consumers. Verify the
  `run` and ZIP dependency views, missing-classifier diagnostics and
  configuration-cache reuse. Extract the same portable ZIP on its selected
  destinations and launch it with stock JDK 25 using the packaged scripts.

**Exit check** · A Linux build produces a portable ZIP that runs on a selected
macOS or Windows destination as well as a selected Linux destination. The
destination supplies JDK 25. Check all four classifier targets before release.

## 3. Build and run the host native executable

1. Spike the official GraalVM Native Build Tools plugin against the published
   counter. Its `nativeCompile` task needs the woven application jar and Java
   dependencies on the module path, host classifier jars on a separate classpath,
   and `mainModule/mainClass` as the entry point. The spike supplied the
   module path and entry through raw compiler arguments and needed separate
   task input wiring. Use a typed task based on the Showcase invocation to
   model both paths and support an explicit GraalVM directory.
   [Phase 3 verification](verification.md#phase-3-host-native-verification) · [Showcase build](../example/build.gradle) · [GraalVM Native Build Tools](https://graalvm.github.io/native-build-tools/latest/gradle-plugin)
2. Give the image task an explicit producer for the woven jar. Compile Java,
   run catalogue and model weaving in order, and package the resulting classes
   and resources before compiling the image. The regular jar already carries
   the catalogue. Stage a copy for model weaving so JVM and native tasks can
   run together without touching javac's directory from the native task.
   Keep the weave stamp contract and use the published classifier jars.
   [Existing weave task](../native/gradle-plugin/src/main/java/dev/goldberry/gradle/weave/WeavePlugin.java)
3. Keep the application's hand-written `reachability-metadata.json`, any
   explicitly configured metadata inputs and the toolkit's jar-supplied FFM
   and reachability metadata in the Native Image invocation. Generate
   additional module-qualified KDL, CSS and `nativeResources` entries and
   register the host classifier payloads on the image classpath. Add
   `build/goldberry/generated-native-metadata/` to GraalVM's existing
   configuration inputs with `-H:ConfigurationFileDirectories`.
   GraalVM composes the registrations. The user's source files, entries
   and conditions stay intact. Track the generated directory and user
   metadata as native build inputs. [Reachability metadata](https://www.graalvm.org/jdk25/reference-manual/native-image/metadata/) · [Metadata directories](https://www.graalvm.org/jdk25/reference-manual/native-image/metadata/AutomaticMetadataCollection/#specify-configuration-files-as-arguments)
4. Apply `nativeImageArgs` and use the application name for the executable
   under `build/native/nativeCompile/`. The explicit `nativeImageMetadata`
   tracing task writes observations separately to `build/goldberry/native-metadata/`
   for review. Resolve `graalvmHome` and check for the platform linker only
   when the selected native task needs them. Record the chosen GraalVM
   version and minimum runner environments.
   [First native application](../book/src/getting-started/first-native-application.md) · [Native Image prerequisites](https://www.graalvm.org/jdk25/reference-manual/native-image/#prerequisites)

**Exit check** · Run `nativeCompile` directly and `nativeRun` from a clean
consumer without a weave flag or library path override. Check the rendered
stylesheet and a bound action, then repeat after editing a model and a
resource. In the same executable, exercise a runtime-only reflective lookup
registered by the application's metadata and a resource lookup registered by
Goldberry. Verify source metadata bytes after compile and trace, and verify
that editing the user metadata rebuilds the executable. Exercise both
orderings of JVM and native tasks and confirm the image compiler receives the
woven jar. Verify Linux AArch64 application images before advertising that
executable target. [Showcase matrix](../.github/workflows/showcase.yml)

## 4. Collect executables from matching builders

A developer on Linux can create a multi-platform JVM ZIP locally with
`distZip` and a Linux executable with `nativeCompile`. When they need a
Windows `.exe` and a macOS executable, `goldberryBuildTargets` dispatches
their already-pushed revision to matching GitHub Actions runners and
collects the artifacts. The GitHub settings identify the consumer's
repository, dispatchable workflow and workflow ref, and supply credentials
for dispatch and artifact retrieval. Local JVM and native tasks configure
and run without those settings. [Hosted build scenario](snapshot/goldberry-gradle-plugin.md#configure-hosted-builds)

1. Build on a matching local host with `nativeCompile`. For other targets,
   provide the optional `goldberry-native.yml` GitHub Actions workflow in the
   consumer starter. Show the selected targets, builders and pushed revision.
   Flag uncommitted changes that a remote build omits. Keep the same revision
   across a request that mixes builders by requiring a clean working tree
   and checking it again after compiling locally.
2. Read the workflow repository, filename and ref from the build file. Use
   `githubToken` as a provider and read it during the remote task. Dispatch
   the workflow with the target list and exact commit SHA.
   Confirm that GitHub can resolve the commit before dispatching it.
   Each worker checks out and verifies that SHA, verifies its OS and CPU, and
   uses GraalVM 25 and its host linker to run `nativeCompile` and a bounded
   smoke test. Keep matrix jobs independent so one failure leaves the other
   target results available. [Workflow dispatch API](https://docs.github.com/en/rest/actions/workflows?apiVersion=2026-03-10#create-a-workflow-dispatch-event)
3. Use the returned run ID to report progress and retrieve only that run's
   artifacts. Include the target, revision and smoke-test result with each
   output. Preserve `.exe` on Windows and executable modes on Unix by uploading
   a tar archive for Unix targets. Install verified artifacts into their target
   directories, and report unavailable runners, timeouts and per-target
   failures with log links. [Artifact permissions](https://github.com/actions/upload-artifact#permission-loss)

**Exit check** · Request Windows and macOS executables from Linux and collect
them locally with their target-side smoke logs. Exercise an unavailable runner
and a partial failure. Confirm that a failed target cannot report an older
artifact as the current result.

## 5. Publish goldberry-gradle-plugin

1. Keep the existing `java-gradle-plugin` and `goldberry.publish` setup. Give
   the canonical declaration the display name `goldberry-gradle-plugin`.
   The build publishes one implementation artifact and both the canonical
   marker and the compatibility marker at the same Goldberry version. The
   current `dev.goldberry` Central namespace covers both marker group IDs.
   [Gradle marker coordinates](https://docs.gradle.org/current/userguide/plugins_intermediate.html#sec:plugin_markers) · [Central namespace rules](https://central.sonatype.org/faq/namespaces-vs-groupids/#how-are-they-related)

   | Publication | Maven coordinates, before the version |
   |---|---|
   | Implementation | `dev.goldberry:goldberry-gradle-plugin` |
   | Canonical marker | `dev.goldberry.application:dev.goldberry.application.gradle.plugin` |
   | Compatibility marker | `dev.goldberry.weave:dev.goldberry.weave.gradle.plugin` |

2. Run the existing [local packaging rehearsal](releasing.md#rehearsing-locally)
   or the Release workflow's manual rehearsal. Check the implementation jar
   contains both Gradle plugin descriptors, both marker POMs depend on the
   exact implementation coordinates, and the publication has sources and
   Javadoc. Resolve the canonical marker with the documented Groovy and
   Kotlin builds, and resolve the compatibility marker with an existing build
   from the isolated Maven repository. The rehearsal uses the same repository
   for artifact checks and standalone TestKit builds with marker resolution
   through `pluginManagement`. [Release workflow](../.github/workflows/release.yml) ·
   [Local rehearsal](releasing.md#rehearsing-locally)
3. Use the existing [Snapshot workflow](../.github/workflows/snapshot.yml)
   and [Publish workflow](../.github/workflows/publish.yml) to stage the
   normal Goldberry `-SNAPSHOT` and verify both markers against the Central
   snapshots repository. For the authorized numbered release, the `v*` tag
   runs the same publication workflow with release signing. Validate the Central
   Portal deployment and publish it through the existing release process.
   Maven Central serves both markers through `pluginManagement.repositories`.
   [Release runbook](releasing.md#cutting-a-release)
4. Promote the guide with the numbered release and record the plugin, its
   coordinates and the removed override in the changelog and installation
   links. After Central syncs, verify both markers and the version-matched
   toolkit with a fresh Gradle user home and run the counter outside the
   Goldberry repository.
   [Staged consumer guide](snapshot/goldberry-gradle-plugin.md)

**Exit check** · Clean Groovy and Kotlin application and library builds use
`dev.goldberry.application`. The counter runs with matching artifacts. An
existing `dev.goldberry.weave` build keeps its weave-only behavior.

## Handoff and progress

- [x] JVM plugin, both markers and standalone counter verified from a test
  Maven repository.
- [x] Optional classifiers and portable distributions verified on Linux x64,
  with archive contents checked for all four targets.
- [ ] Run the extracted distributions on Windows x64, macOS AArch64 and
  Linux AArch64.
- [x] Host executable compilation, launch and metadata tracing on Linux x64.
  [Phase 3 verification](verification.md#phase-3-host-native-verification)
- [ ] Verify host executables on Windows x64, macOS AArch64 and Linux AArch64.
- [x] Hosted dispatch, partial failures and artifact collection exercised
  with local API fixtures and the workflow's scripts.
  [Phase 4 verification](verification.md#phase-4-hosted-build-verification)
- [ ] Collect executables and smoke logs from matching live GitHub runners.
- [x] Stage both Maven plugin markers, validate the package and resolve the
  publications in clean Groovy and Kotlin consumer builds.
  [Phase 5 verification](verification.md#phase-5-plugin-publication-verification)
- [ ] Snapshot and release publications verified from clean Groovy and Kotlin
  consumers.
- [x] Draft the [consumer guide](snapshot/goldberry-gradle-plugin.md) with
  equivalent Groovy and Kotlin settings.
- [ ] Hand the shared fixture and task contract to the IDE wizard and run
  configurations.

Record results in [Verification](verification.md#gradle-application-and-ide-plugin-acceptance).
Track implementation under [TODO](TODO.md#downstream-gaps) and summarize
milestones in [Status](status.md#current-development).
