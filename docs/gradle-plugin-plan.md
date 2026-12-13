# goldberry-gradle-plugin plan

Use the [standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
for the remaining platform, publication and IDE work. The
[consumer guide](snapshot/goldberry-gradle-plugin.md) defines the Gradle tasks
and settings for both DSLs. [Acceptance criteria](verification.md#gradle-application-and-ide-plugin-acceptance)

## Qualify the remaining desktops

- Run the counter on Windows x64, macOS AArch64 and Linux AArch64. On each
  desktop, launch the same portable JVM ZIP built on Linux with stock JDK 25.
  Check that the macOS launcher starts on the first thread.
- On each of those hosts, build and run the counter with GraalVM for JDK 25
  and the host linker. Check the packaged stylesheet and bound action after
  editing the model and CSS. Add a Linux AArch64 application-image job to the
  [Showcase matrix](../.github/workflows/showcase.yml) and run the counter
  on ARM hardware before advertising that executable target.

## Collect executables from live runners

Use a pushed counter revision with the
[consumer workflow](../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml)
and a matching plugin and toolkit version that the runners can resolve.
From Linux, request Windows and macOS together.

```sh
./gradlew goldberryBuildTargets -Pgoldberry.targets=windows-x64,macos-aarch64
```

Check the revision, executable and smoke log under each target directory.
Verify the Windows suffix and Unix executable permissions. Repeat with
an unavailable runner and a failing matrix job. Successful jobs must still
return their artifacts, and a failed target must never report a stale file
as its result. [Hosted build settings](snapshot/goldberry-gradle-plugin.md#configure-hosted-builds)

## Publish goldberry-gradle-plugin

1. Run the hosted [publication rehearsal](releasing.md#rehearsing-locally)
   and verify both plugin markers from Central snapshots.
2. At the authorized numbered release, promote the consumer guide and
   document the plugin coordinates and migration from `weaverVersion`.
   Follow the [release runbook](releasing.md#cutting-a-release).
3. For both snapshot and release, resolve `dev.goldberry.application` and
   `dev.goldberry.weave` from fresh Gradle user homes in Groovy and Kotlin
   builds. Run the counter outside the checkout. Verify that the toolkit,
   classifiers and weaver match the plugin release and that existing
   weave-only projects keep their launch settings.

## Handoff and progress

Share the counter fixture, checked wrapper and task contract with the
[IDE wizard and run configurations](ide-plugin-plan.md#4-generate-a-runnable-project-and-launch-both-targets).
Track target availability and publication in
[Verification](verification.md#gradle-application-and-ide-plugin-acceptance).
The [managed guest proposal](gradle-plugin-building-plan.md) covers future
local builds for other desktops.
