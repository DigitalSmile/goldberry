# Gradle plugin progress

The implementation lives in [native/gradle-plugin](../native/gradle-plugin/).
The [plugin plan](gradle-plugin-plan.md) covers host and hosted builds.
The [cross-compilation plan](cross-compilation.md) covers foreign native targets.
[Verification](verification.md#native-distribution-acceptance) covers the
repeatable checks. See the [earlier run logs](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md)
for local rehearsals and CI investigations through `30d2dcda`.

## Application tooling

### 2026-12-22 · Cross-compilation qualification

- [x] Exercise the three-target graph offline from a path with spaces.
  Check configuration-cache reuse and transfer separate dependency manifests.
- [x] Build the [Showcase](../native/cross/showcase/README.md) with its
  optional libraries and require the requested desktop presentation path.
- [x] Validate paired comparisons and reviewed supplemental data before
  offline signing. Separate immutable staging from anonymous verification
  and the protected stable update. [Procedure](catalog-qualification.md)
- [ ] Collect the remaining hosted and OS-specific evidence.
  [Results and open checks](verification.md#cross-compilation-qualification)

### 2026-12-22 · Linux ARM64 host and destination checks

- [x] Select Windows x64 and macOS ARM64 alongside Linux x64 on Linux
  ARM64. Generate both objects with Linux ARM64 CE, link on a Mac and
  exercise the [relocated Counters](verification.md#linux-arm64-host-and-end-to-end-ci).
- [x] Add a [manual end-to-end workflow](../native/cross/e2e/README.md)
  for selected directions and target controls.
- [x] Run the hosted Linux ARM64 row and review each destination report.
  All three links passed. The Linux x64 job missed a flat download
  and the [recovered binary](verification.md#hosted-cross-compilation-e2e)
  passed under QEMU.
- [x] Repeat the matrix with the corrected plugin and verifier. Both
  Linux destinations ran the [previously missed Counters](verification.md#windows-host-provider-discovery).

### 2026-12-22 · Windows x64 host

- [x] Wire both Linux targets and macOS ARM64 to the Windows host.
  Select executable names by target, probe the required tools and use
  response files for long paths. Check the shared builder against the
  Windows and destination JMODs.
  [ADR-0837](snapshot/adr/0837-the-windows-builder-retains-its-host-runtime.md) ·
  [Verification](verification.md#windows-x64-host)
- [x] Reproduce the Windows builder's [SunMSCAPI registration](verification.md#windows-host-provider-discovery)
  and verify the target provider order before analysis.
- [x] Repeat the individual Windows builds and shared Mac comparison on
  [Actions](verification.md#apple-silicon-e2e-allocation).

### 2026-12-21 · Apple Silicon to Windows x64

- [x] Check the Mac COFF link, build the Windows probe and a minimal main,
  then build Counter for Windows x64 and both Linux targets together.
  [ADR-0836](snapshot/adr/0836-the-windows-object-writer-uses-the-target-cpu.md) ·
  [Verification](verification.md#apple-silicon-to-windows-x64)
- [x] Run the Mac-built Windows main, probe and Counter under Wine with
  a [Unicode file control](verification.md#apple-silicon-to-windows-x64).
- [ ] Compare the [Mac-built Windows binaries](verification.md#apple-silicon-to-windows-x64)
  with native controls on Windows x64.

### 2026-12-21 · Apple Silicon to Linux

- [x] Select the target sysroot, JDK modules, file flags and foreign linker
  on the Mac. Build [Linux ARM64](verification.md#apple-silicon-to-linux-arm64)
  and [Linux x64](verification.md#apple-silicon-to-linux-x64) Counters together
  and run each in its own guest. [ADR-0835](snapshot/adr/0835-the-mac-to-linux-link-check-is-independent-of-native-image.md)
- [ ] Compare the same executables with native controls on each Linux desktop.
  [Open checks](verification.md#apple-silicon-to-linux-x64)

### 2026-12-21 · Multi-target cross-compilation

- [x] Select all requested cross tasks after the DSL is configured,
  share preparation and weaving, and isolate target metadata, compilers,
  outputs and progress. [ADR-0834](snapshot/adr/0834-cross-compilation-shares-inputs-and-isolates-targets.md) ·
  [Verification](verification.md#multi-target-cross-compilation)

### 2026-12-21 · Signed catalog updates

- [x] Merge passing reports, protect withdrawals and promote verified
  ZIPs on a loopback registry. Refresh one snapshot per signer and
  replay the selected digest offline. [Verification](verification.md#signed-catalog-updates)
- [ ] Collect the [complete evidence](cross-compilation.md#moving-catalog)
  from real target jobs, distribute a production verification key and
  run an authorized live promotion and recovery.

### 2026-12-21 · Windows and macOS Gradle targets

- [x] Use the application's woven JAR, metadata and target libraries to
  build a Windows x64 PE or macOS ARM64 Mach-O executable on Linux x64.
  [ADR-0832](snapshot/adr/0832-gradle-links-windows-and-macos-executables-on-linux.md) ·
  [Verification](verification.md#gradle-windows-and-macos-cross-builds)
- [x] The user confirmed both [Gradle distributions](verification.md#gradle-windows-and-macos-cross-builds) worked.
- [ ] Compare hash-identified runs with native builds and record the OS
  versions and individual checks. [Checks](verification.md#gradle-windows-and-macos-cross-builds)

### 2026-12-21 · Windows build without Docker

- [x] Rebuild the standalone probe and woven Counter, link with Linux
  LLD and smoke-test directly under Wine. Record the separate Windows
  confirmation. [Instructions](../native/windows-cross/README.md#build-on-linux-without-docker)
  · [Verification](verification.md#windows-link-without-docker)

### 2026-12-20 · Cross-compilation inputs

- [x] Replace the virtual machine backend with host checks and explicit
  candidate preparation. Measure the four platforms independently in
  [nightly CI](../.github/workflows/toolchains.yml).
  [Decision](snapshot/adr/0828-nightly-ce-measurements-are-candidates.md) ·
  [Verification](verification.md#nightly-ce-manifests)
- [x] Publish a single ZIP to GHCR and verify its anonymous retrieval
  before moving `nightly`. The plugin fetches candidates by ZIP hash.
  [First public upload and offline replay](verification.md#nightly-ce-manifests)
- [x] Discover all published CE 25+ releases, verify the complete matrix
  before publication and preserve older single-release pins.
  [All 36 manifests and offline selection verified](verification.md#nightly-ce-manifests)
- [x] Sign a pinned catalog offline and verify approved directions, expiry,
  revision history and withdrawals. [ADR-0829](snapshot/adr/0829-signed-catalogs-qualify-individual-build-directions.md)
  · [Verification](verification.md#signed-catalogs-and-linux-control)
- [x] Add the Linux x64 native control to `goldberryCrossCompile`.
  [Usage](snapshot/goldberry-gradle-plugin.md#build-the-linux-x64-control)
  · [Verification](verification.md#signed-catalogs-and-linux-control)
- [x] Cross-compile the embedded Linux ARM64 Counter from x64 and run the
  probe and offscreen application under QEMU.
  [ADR-0830](snapshot/adr/0830-linux-arm64-cross-builds-use-a-private-host-jdk.md)
  · [Verification](verification.md#linux-arm64-cross-build)
- [x] Select the x64 target on a Linux ARM64 compiler host. Verify the
  reverse patches and measurements, build with an emulated ARM64 JVM
  and run the relocated Counter on x64. [Verification](verification.md#linux-x64-cross-build)
- [x] Produce checked Windows x64 COFF objects from Linux x64 in the
  [standalone prototype](../native/windows-cross/README.md).
  [ADR-0831](snapshot/adr/0831-the-linux-windows-build-stops-at-a-checked-coff-object.md)
  · [Verification](verification.md#windows-x64-objects)
- [x] Prepare the [Windows check kit](verification.md#windows-link-and-control-kit)
  and run the two Windows JVM checks under Wine.
- [x] Include [SunMSCAPI and Win64 error capture](verification.md#windows-provider-and-call-state)
  in both objects. Reject objects missing the provider or Winsock symbols.
- [x] [Link and smoke-test Windows executables under Wine](verification.md#windows-msvc-link-under-wine)
  with MSVC and LLD. Reject an unwoven Counter before image analysis.
- [ ] Link the [Windows objects](verification.md#windows-link-and-control-kit)
  on a Windows runner and compare both programs to native controls.
- [ ] Qualify both Linux directions against native controls on hardware and
  verify [automatic promotion and recovery](cross-compilation.md#automatic-updates).

### 2026-12-17 · Local runtime libraries

- [x] Stage local variants for the current platform, generate a
  versioned descriptor and resolve entries with
  `GoldberryNativeLibraries.path(name)`. Run the counter's FFM calls on the
  JVM and in Native Image. Move the native bundle to a clean Linux x64 machine
  and verify failure and recovery for both the descriptor and support file.
  [Example](snapshot/goldberry-gradle-plugin.md#load-a-local-native-library) ·
  [Decision](snapshot/adr/0821-native-library-names-resolve-from-a-movable-directory.md) ·
  [Verification](verification.md#native-library-descriptors)

### 2026-12-16 · Native task ownership

- [x] On Linux x64, run the project's Gradle 9.1.0 Wrapper with GraalVM
  Community 25.4.4.1.1 and Native Build Tools 1.1.21. Preserve the
  [native task owner](snapshot/adr/0816-one-plugin-owns-the-native-tasks-in-each-project.md)
  in each project. [Host rehearsal](verification.md#native-task-ownership)

## Native distributions

| Milestone | State | Next evidence |
|---|---|---|
| 1. Resolve prebuilt libraries | Release automation implemented | Run the hosted rehearsal and qualify the [seven release assets](releasing.md#native-release-archives) on their target runners. Check a published tag. |
| 2. Select linkage | Embedded, dynamic and static host builds | Verify static executables on Linux AArch64 and macOS AArch64. Qualify Windows static dependencies with MSVC. |
| 3. Place application resources | Embedded, external and hybrid host builds | Qualify the remaining desktop combinations. |
| 4. Stage, package and verify | Runnable directories, host DEB, MSI and DMG tasks, signing options and multi-file collection | Qualify native installer tools, clean desktops and live runners before adding formats. |
| [Build progress and logs](gradle-plugin-plan.md#build-progress-and-logs) | Target logs, plain and rich replay, transfer progress, compiler diagnostics, installer exits and smoke evidence | Verify live cancellation, connect the IDE build views and qualify the remaining platform tools. |

### 2026-12-16 · Installer reports and console compatibility

- [x] Keep installer artifact reporting within the progress owner's lifetime.
  Check console replay on Gradle 9.2.0 and 9.9.3, including Unicode changes
  on configuration cache reuse. Exercise exact checksum separators when
  checking the Portal JAR.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-and-qodana-on-657fe56a)

### 2026-12-15 · Terminal progress and tool results

- [x] Render live events and replay with the current Gradle console
  settings. Use event time to throttle repeated updates. Show nested
  steps, elapsed time and a list of measured outputs for each successful
  target. Keep the text and event logs plain.
- [x] Report downloaded bytes for release archives and hosted results
  with known and unknown lengths. Record host installer tool exits,
  launch failures and cancellation. Separate validation of hosted smoke
  evidence from local collection. Keep verified artifacts visible when
  the shared workflow is cancelled.
- [ ] Qualify live cancellation and the remaining desktop tools.
  Connect the IDE clients and extend reporting to application tests.
  [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](verification.md#native-build-console-and-tool-events)

### 2026-12-14 · Native build reports and replay

- [x] Share the build ID across native tasks in each application project.
  Record Gradle cache restores, skips and up-to-date work even when
  no task action runs. Keep the standalone archive resolver usable.
- [x] Order concurrent events per target and replay them with
  `goldberryReplayBuild`. Keep compiler diagnostics in the plain log
  and numeric phases and exit codes in the event stream.
- [x] Nest signing, notarization, hosted dispatch, queue and transfer
  under the corresponding task. Keep completed targets on cancellation.
  Exercise split credentials, control characters and signed URLs.
- [ ] Connect the [IDE clients](ide-plugin-plan.md#native-packaging-and-live-build-progress),
  check disconnects, qualify real platform signing and cancel a live hosted build.
  [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](verification.md#native-distribution-acceptance)

### 2026-12-14 · Windows and macOS installers

- [x] Select the host installer through `nativePackage` and `nativeVerify`.
  Reject incompatible task requests and formats before native compilation.
- [x] Generate WiX components with a stable upgrade code and a menu
  shortcut. Inspect the MSI and support timestamped Authenticode signing.
- [x] Lay out an application bundle and resolve external resources,
  dynamic libraries and layout files after relocation. Build and inspect
  a DMG with optional Developer ID signing and notarization.
- [x] Extend the workflow and collector to unsigned MSIs and DMGs. Reject
  remote Windows and macOS signing requests before dispatch.
- [ ] Run the native tool tests and counter lifecycle on Windows x64 and
  macOS AArch64. Verify signed releases with protected credentials.
  [Guide](snapshot/goldberry-gradle-plugin.md#configure-native-installers) ·
  [Acceptance](verification.md#native-distribution-acceptance)

### 2026-12-14 · Staged applications and Debian packages

- [x] Stage the executable with selected companion files and archive
  notices. Retain executable permissions, reject links and exclude
  intermediates. Repackage external edits without relinking.
- [x] Build a root-owned DEB as an ordinary user. Install a desktop entry
  and optional PNG. Verify the checksum and rebuild the archive for
  comparison. Check an optional detached signature with GnuPG.
- [x] Collect the runnable directory and package for each selected Linux
  builder. Exercise the worker protocol with local fixtures, including
  unsafe paths, missing files and mismatched hashes.
- [ ] Qualify the hosted workflow and clean target installs on both Linux
  architectures. Add [RPM and portable archives](gradle-plugin-plan.md#4-stage-package-and-verify).
  [Guide](snapshot/goldberry-gradle-plugin.md#stage-a-runnable-directory) ·
  [Verification](verification.md#native-distribution-acceptance)

### 2026-12-13 · Application resource placement

- [x] Support `resources.mode` and `resources.external` in both Gradle DSLs.
  Filter the image JAR and metadata together. Keep the complete woven
  application for tracing. Reject multi-file resources in the current
  executable collector.
- [x] Resolve indexed resources beside the executable. Check module and
  loader ownership and reject paths that leave the resource directory.
  Read nested imports, images, fonts, KDL, SVG and application data.
- [x] Change an external stylesheet and verify that only the staged
  contents change. Check relocation, missing assets, symlinks and a
  return to the embedded default.
  [Guide](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live) ·
  [Verification](verification.md#native-distribution-acceptance)
- [x] Use the tested layout for `nativeDistribution`, packaging and
  verification. Extend hosted collection to multi-file Linux artifacts.

### 2026-12-13 · Static host executables

- [x] Generate private lookup tables from the five native export lists.
  Probe all 579 addresses, missing names and ABI calls on Linux x64.
- [x] Compile the selected bridges with GraalVM for JDK 25. Link core and
  the requested optional libraries. Retain layout checks and explicit
  overrides. Exclude the WebView shim from the application link.
- [x] Run the counter and a Media, Vector and HTML probe after moving
  each executable without its build directory. Record the host compiler
  outcome and executable size in the build logs.
  [Guide](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable) ·
  [Verification](verification.md#native-distribution-acceptance)
- [x] Check that WebView binds an explicitly supplied shared shim and
  ignores an unrequested library beside the executable.
- [ ] Verify the remaining targets, a live WebView page and the Showcase.
  Keep hosted collection on embedded builds.

### 2026-12-13 · Release production and host linkage

- [x] Build the four dynamic ZIPs from the classifier inputs. Merge
  static archives for Linux x64, Linux AArch64 and macOS AArch64. Require
  native link and ABI probes before the platform uploads.
- [x] Assemble seven ZIPs and their SHA-256 manifest, check each ZIP with
  the resolver and bundle the manifest in the plugin before signing.
  Attach the files to the tag draft. Keep the dispatch rehearsal private
  to the workflow run. [Release runbook](releasing.md#native-release-archives)
- [x] Support [dynamic host builds](snapshot/goldberry-gradle-plugin.md#ship-libraries-beside-the-executable)
  with libraries and layouts beside the executable. Keep embedded builds
  as the default. Reject multi-file builds in the single-file collector.
- [x] Run the Linux x64 counter after relocation with an unusable temp
  directory. Link the five static archives together, check 579 symbols
  and call all five ABI functions. Rehearse draft uploads offline.
- [ ] Verify the hosted matrix and a live tag, including the signed plugin
  and asset checksums. [Open checks](verification.md#native-distribution-acceptance)
- [x] Supply private static symbol tables to the Native Image build and
  exercise calls and data symbols after relocation on Linux x64.
- [ ] Supply MSVC-compatible Media and Vector archives for Windows.

### 2026-12-13 · GitHub Release downloads and offline builds

- [x] Resolve the exact numbered tag and asset for the chosen target and
  linkage. Require one separately trusted digest before any request.
- [x] Check downloads and cached ZIPs against the same SHA-256 pin before
  extraction. Reuse the archive across projects and report cache decisions
  and byte counts in the [task logs](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive).
- [x] Verify cold and cached transfers, offline hits and misses, corruption,
  interrupted downloads, cancellation and signed URL redaction using a
  [local HTTP fixture and TestKit](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance).

### 2026-12-13 · Local archive rehearsal

- [x] Register `goldberryResolveNativeLibraries` for applications. Use
  the plugin version, one existing distribution target and an explicit
  archive variant. Leave `nativeCompile`, `nativeRun` and JVM tasks alone.
- [x] Check a separately supplied SHA-256 manifest before unpacking.
  Stage core, selected optional libraries, layout files and notices.
- [x] Record per-attempt module counts and outcomes in Gradle, `build.log`
  and `events.jsonl`.
- [x] Check both Gradle DSLs with synthetic ZIPs. Rehearse a dynamic
  archive with local Linux x64 classifiers and compare the extracted
  files before and after Gradle build-cache restoration.

### Local ZIP format

Use the [local archive command](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive).
For example, `goldberry-2026.4-SNAPSHOT-linux-x64-dynamic.zip` with core
and Media has the following `manifest.properties` at its root.

```properties
schema=1
version=2026.4-SNAPSHOT
target=linux-x64
linkage=dynamic
modules=core,media
core.abi=30
media.abi=3
toolchain=gcc
systemLibraries=libc
```

List each included module once. Use its directory and platform library
name from the table. Include `webview.abi=9` only when shipping the shim.
The ABI values describe the current bindings. The task checks declarations
and sidecars. Actual exported symbols and platform compatibility still need
target qualification.

| Directory | ABI key and value | Library base name | Required sidecar |
|---|---|---|---|
| `core/` | `core.abi=30` | `goldberry` | — |
| `core/` | `webview.abi=9` | `goldberry-webview` | — |
| `media/` | `media.abi=3` | `goldberry-media` | `media-layout.properties` |
| `vector/` | `vector.abi=1` | `goldberry-vector` | `vector.properties` |
| `html/` | `html.abi=1` | `goldberry_litehtml` | — |

Use `lib<base>.so` on Linux, `lib<base>.dylib` on macOS and `<base>.dll`
on Windows. Static archives use `lib<base>.a` or `<base>.lib` on Windows.
The example includes `core/libgoldberry.so`, `media/libgoldberry-media.so`,
`media/media-layout.properties` and `notices/NOTICE`. Include applicable
licences and notices under `notices/` as `LICENSE`, `THIRD-PARTY-NOTICES.md`,
`<name>-LICENSE.txt` or `<name>-NOTICE.txt`. Release ZIPs also include
the full set of `notices/licenses/<name>.txt` texts and list the payload
paths in the manifest's `files` field. The verifier allows up to
1,024 entries and 1 MiB per metadata file. The ZIP and the total expanded
contents each have a 512 MiB limit.

## Gradle Plugin Portal

### 2026-12-16 · Single application plugin

- [x] Configure both repositories to publish only `dev.goldberry.application`.
  Register catalogue generation and model weaving inside that plugin.
  Keep `goldberry-weaver` as the versioned build tool.
- [x] Check both repositories for a single descriptor and the absence
  of a separate weaving marker. Test library builds in both DSLs.
  [Verification](verification.md#single-gradle-plugin-marker)

### 2026-12-15 · Release handoff

- [x] Share the application declaration and configuration cache metadata.
  Stage the application marker in the separate publishing build and
  verify the native checksum manifest.
- [x] Test both DSLs with separate plugin and dependency repositories.
  Compare all three JARs and check rejection of missing plugin markers.
- [ ] Set up the protected environment, validate a public tag, submit
  after authorization and verify the approved listing.
  [Procedure](releasing.md#gradle-plugin-portal) ·
  [Checks](verification.md#gradle-plugin-portal-rehearsal)

## Other plugin work

The [consumer guide](snapshot/goldberry-gradle-plugin.md) covers the existing
weaving, JVM, host executable and hosted build tasks.
See the [local publication checks](verification.md#single-gradle-plugin-marker).
Desktop qualification,
live runners and marker publication remain [open](verification.md#gradle-application-and-ide-plugin-acceptance).
The [single-host packaging check](verification.md#single-host-build-matrix)
covers the contents of the foreign archives. Target launches require their
own verification.
