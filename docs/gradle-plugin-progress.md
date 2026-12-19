# Gradle plugin progress

The implementation lives in [native/gradle-plugin](../native/gradle-plugin/).
The [plugin plan](gradle-plugin-plan.md) covers host and hosted builds.
The [building plan](gradle-plugin-building-plan.md) covers managed guests.
[Verification](verification.md#native-distribution-acceptance) records
commands, results and remaining acceptance checks.
The [December 13 rehearsal](verification.md#december-13-ci-and-release-rehearsal)
covers the Linux static link, Windows cache isolation and local consumers.

## Managed guest builds

### 2026-12-19 · Linux guest accelerators

- [x] **P5-02, backend selection.** Report the backend for both Linux
  tasks. Enforce the emulation policy on same-architecture builds.
  Give Linux x64 KVM its own install, build and clean-runtime commands.
- [x] **P5-02, Linux x64 KVM.** Provision Ubuntu, compile the counter
  and its libraries, collect the results, verify clean relocation,
  cancel a job and reuse the disk for a fresh build.
- [x] **P5-02, TCG on Linux x64.** Exercise cancellation, recovery
  and clean relocation for both Linux x64 and Linux ARM64 guests.
- [ ] Qualify ARM64 hardware acceleration on a matching host.
  [Guide](snapshot/goldberry-gradle-plugin.md#use-kvm-for-a-linux-x64-guest) ·
  [Decision](snapshot/adr/0826-linux-guest-builds-select-one-accelerator.md) ·
  [Verification](verification.md#linux-guest-accelerators)

### 2026-12-19 · Linux ARM64 guest builds

- [x] **P4-05, P5-01.** Add separate ARM64 preparation and custom build
  tasks. Stage the Ubuntu ARM64 kernel and compiler packages independently
  of the host compiler. Bind the worker greeting, receipt and ELF checks
  to the requested target. Build the Native Image counter from source,
  exercise both callbacks and relocate the result to a compiler-free
  ARM64 guest under TCG.
- [ ] Automatic dependency staging needs target-specific artifact
  resolution for cross-builds.
  [Guide](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-arm64-guest) ·
  [Decision](snapshot/adr/0825-linux-arm64-boots-a-pinned-kernel-and-uses-target-tools.md) ·
  [Verification](verification.md#linux-arm64-guest-builds)

### 2026-12-19 · Linux x64 runtime inspection

- [x] **P0-09 and P4-05, Linux x64.** Read ELF64 program headers in Java.
  Check the combined library layout before guest tests and the returned
  files after shutdown. Record hashes, search paths, dependencies and
  version requirements in the job directory. Verify a moved counter
  without a compiler or JDK.
- [ ] Extend inspection with each remaining platform recipe. Qualify
  reusable clean runtime images separately from the counter fixture.
  [Guide](snapshot/goldberry-gradle-plugin.md#check-linux-library-dependencies) ·
  [Decision](snapshot/adr/0824-linux-guest-builds-check-the-staged-and-returned-elf-files.md) ·
  [Verification](verification.md#linux-x64-guest-elf-inspection)

### 2026-12-18 · Automatic Linux x64 application builds

- [x] Prepare and verify a cached toolchain disk from Gradle. Reuse the
  Linux image recipe, a trusted local GraalVM, compiler and Wrapper.
  Keep explicit tool archives and prepared disk overrides.
- [x] Stage the running application plugin and resolved Maven modules for
  the offline Wrapper. Run the standard test and distribution tasks and
  support a packaged smoke check. Keep the custom task path independent.
- [x] Build the desktop counter through `goldberryBuildLinuxX64` with
  both JVM and Native Image packaging. Check each returned launcher on
  the host and verify the JUnit XML, job receipt and smoke result.
  [Guide](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest) ·
  [Decision](snapshot/adr/0823-automatic-guest-builds-use-a-job-local-maven-repository.md) ·
  [Verification](verification.md#automatic-linux-x64-guest-builds)

### 2026-12-18 · Project-selected Linux x64 builds

- [x] **P2-03–08, Linux x64.** Register `goldberryBuildLinuxX64`, serialize
  guest jobs within the build, stage selected workspace files and invoke
  one project task through the offline Wrapper. Validate the execution
  context, disable nested dispatch and collect the distribution, receipt
  and test reports in a fresh job directory.
- [x] **P4-02–03.** Stage classifier artifacts and the declared output
  of a guest task with include patterns and prefix removal. Preserve the
  existing runtime descriptor and the separation from host producers.
- [x] **P3, managed counter.** Build the Native Image counter on the
  provisioned Ubuntu disk. Verify both foreign-call tests, the packaged
  application and a moved distribution in a compiler-free VM. Reuse
  the disk to check an offline classifier alongside a guest producer.
- [ ] Qualify additional toolchains and hosts, other binary formats,
  provenance and ZIP outputs. Add the remaining target and aggregate tasks.
  [Guide](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest) ·
  [Decision](snapshot/adr/0822-a-managed-build-runs-one-project-task-in-a-disposable-guest.md) ·
  [Verification](verification.md#managed-linux-x64-application-build)

### 2026-12-17 · Local runtime libraries

- [x] **P3-05.** Stage local variants for the current platform, generate a
  versioned descriptor and resolve entries with
  `GoldberryNativeLibraries.path(name)`. Run the counter's FFM calls on the
  JVM and in Native Image. Move the native bundle to a clean Linux x64 VM
  and verify failure and recovery for both the descriptor and support file.
  [Example](snapshot/goldberry-gradle-plugin.md#load-a-local-native-library) ·
  [Decision](snapshot/adr/0821-native-library-names-resolve-from-a-movable-directory.md) ·
  [Verification](verification.md#native-library-descriptors)

### 2026-12-17 · Ubuntu Minimal x64

- [x] **P3-01, private worker.** Verify a dated Ubuntu Minimal image
  and prepare a QCOW2 overlay with a NoCloud CD. Stage only the trusted
  toolchain archive. Require the guest's native compiler check, a
  provisioning response and shutdown before caching the disk. Reuse it
  offline and run the JVM counter on a disposable snapshot.
  [Recipe](../native/guest-engine/probe/README.md#prepare-a-linux-x64-cloud-image) ·
  [Decision](snapshot/adr/0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md) ·
  [Verification](verification.md#linux-x64-cloud-image)

### 2026-12-17 · Linux x64 Native Image counter

- [x] **P3-02, local inputs.** Prepare a reusable offline image with
  GraalVM Community 25.4.4.1.1, GCC, binutils, development headers and
  the Java agent. Reject a corrupt cache entry. Check that replacing
  the compiler selects another entry.
  [Recipe](../native/guest-engine/probe/README.md#build-a-native-linux-counter) ·
  [Verification](verification.md#linux-native-guest-counter)
- [x] **P3-04, fixture.** Link a pair of adjacent libraries and exercise
  a downcall and an upcall through a Goldberry property. Verify a moved
  application in a minimal VM without a compiler or JDK.
  [Decision](snapshot/adr/0818-a-guest-build-uses-a-private-agent-channel.md)
- [x] **P3-03, P3-06 and P3-07, private fixture.** Run the Wrapper
  in two fresh VMs with one compiler image. Return the executable,
  libraries and smoke report after shutdown. A Java edit changed the
  counter from 1 to 3 while the native test still returned 41.
  [Evidence](verification.md#linux-native-guest-counter)

### 2026-12-17 · Independent engine releases

- [x] **P1-02, local installation.** Use an independent engine version
  and ABI, verify each runner handoff and generate host pins. Resolve
  a local Linux x64 worker, recheck the offline cache and boot both
  test guests from it. [Decision](snapshot/adr/0819-guest-engines-have-independent-release-tags.md) ·
  [Verification](verification.md#guest-engine-releases)
- [ ] Rehearse the three-host [release workflow](releasing.md#guest-engine-releases).
  Qualify distribution, then verify the published archives before
  promoting their digests into the plugin.

### 2026-12-17 · Offline Linux application job

- [x] **P2-05, P2-07 and P2-08, private fixture.** Boot Linux x64
  under TCG and check the Java agent on a dedicated virtio port.
  Transfer a curated multi-project workspace to the disposable guest.
  Run the project's Wrapper, weave and smoke-test a Goldberry JVM counter
  and return two JARs and a report after a clean shutdown.
  [Agent decision](snapshot/adr/0818-a-guest-build-uses-a-private-agent-channel.md) ·
  [Verification](verification.md#linux-guest-application-job)

### 2026-12-16 · Worker control and macOS observation

- [x] **P1-03, private adapter.** Check the ABI version and the compiled
  capabilities of each of the three Linux x64 libraries. Reject malformed
  arguments and repeated entry. [ABI](../native/guest-engine/README.md#private-worker-abi)
- [x] **P1-04, test guests.** Exercise the [GBW/1 protocol](../native/guest-engine/probe/README.md#control-one-test-guest)
  through the relocated launcher. Cancel a live guest while its peer
  remains responsive. Check disconnection and native failure separately.
  [Verification](verification.md#guest-worker-control)
- [ ] **P0-08.** First-boot logs separate the general key-removal warning
  from successful D-key revocation. A second boot started WindowServer
  and loginwindow. The fallback display still showed the boot bar.
  Confirm Setup Assistant on an interactive display, then qualify
  account and agent setup. [Evidence](verification.md#macos-second-boot-under-tcg)
- [x] Run a project Wrapper in a separate [Linux OS guest](verification.md#linux-guest-application-job).

### 2026-12-16 · Phase 0 planning

- [x] **P0-01** Select the four guest IDs independently of distribution
  classifiers. Freeze a versioned plan with the application project, requested
  toolchain, emulation policy and runtime library variants. Keep repository
  artifacts unresolved and producer task paths pending.
- [x] **P0-06** Exercise `goldberryDoctor --targets=linux-arm64,windows-x64`
  in Groovy and Kotlin subprojects. Schedule only the selected checks,
  reuse the configuration cache and leave the host producer untouched.
  A standalone Gradle 9.2.0 consumer and Gradle 9.9.3 TestKit both passed
  on JDK 25. [Results](verification.md#managed-guest-planning)
- [x] **P0-02** Select the starting matrix. On Linux x64, run the project's
  Gradle 9.1.0 Wrapper with GraalVM Community 25.4.4.1.1 and Native Build
  Tools 1.1.21. Preserve the [native task owner](snapshot/adr/0816-one-plugin-owns-the-native-tasks-in-each-project.md)
  in each project. Record the four candidate archive digests in the doctor.
  [Host rehearsal](verification.md#managed-guest-toolchain-and-engine)
- [x] **P0-03** Pin [Reims, UTM and the shared build port](../native/guest-engine/README.md).
  Verify the patched tree and link the image tool and both system libraries.
- [ ] **P0-04** The [packaged JDK 25 worker](snapshot/adr/0815-each-shared-engine-runs-in-a-fresh-worker.md)
  passed x86 and AArch64 TCG boot, shutdown, fresh restart and concurrent
  workers after relocation on Linux x64. Run the [signed image](../native/guest-engine/probe/README.md#run-the-packaged-worker)
  on Apple Silicon with HVF. [Engine checks](verification.md#packaged-guest-worker)
- [x] **P0-05** The packaged shared engine booted macOS 27.3 (26C62)
  through Ambrosia 0.1.3 under TCG on Linux x64. Verified kernel handoff,
  the guest reset, restore finalization and the paired APFS Data volume
  on a private copy. The guest reported a key-removal warning. The
  signed Apple Silicon check remains under P0-04.
  [Local preparation](verification.md#local-macos-image-preparation) ·
  [First boot](verification.md#macos-first-boot-under-tcg)
- [ ] **P0-07–09** Investigate TPM, macOS setup and PE and Mach-O inspection.
  Other host and guest combinations still require qualification.
- [ ] **P1-01, P2-01 and P2-03** Extend the declaration model with
  resolved profiles and job results. Extend the Linux x64 execution
  task to additional targets as their backends qualify.
  [Roadmap](gradle-plugin-building-plan.md#17-implementation-roadmap-and-work-packages) ·
  [Guide](snapshot/goldberry-gradle-plugin.md#check-a-managed-guest-plan) ·
  [Verification](verification.md#managed-guest-planning)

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
  [Verification](verification.md#snapshot-and-qodana-on-657fe56a)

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
  [Acceptance and results](verification.md#native-distribution-acceptance)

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
  and asset checksums. [Evidence and open checks](verification.md#native-distribution-acceptance)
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
  [local HTTP fixture and TestKit](verification.md#native-distribution-acceptance).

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
  [Results](verification.md#gradle-plugin-portal-rehearsal)

## Other plugin work

The [consumer guide](snapshot/goldberry-gradle-plugin.md) covers the existing
weaving, JVM, host executable and hosted build tasks.
See the [local publication checks](verification.md#single-gradle-plugin-marker).
Desktop qualification,
live runners and marker publication remain [open](verification.md#gradle-application-and-ide-plugin-acceptance).
See [managed guest builds](#managed-guest-builds) for the separate local
VM work. Resolving an archive for another platform does not run a guest
or establish that the target can build or launch an application.
