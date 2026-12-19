# TODO

Open implementation work and decisions. See [Status](status.md) for current
capabilities and [Verification](verification.md) for outstanding checks.

## Downstream gaps

- **Gradle and IDE plugins.** Verify portable JVM distributions and host
  executables across the runner matrix. Verify collection from live hosted
  builders. Verify the application marker in clean snapshot and release
  consumers. Complete the [first Plugin Portal submission](releasing.md#gradle-plugin-portal)
  and check the default plugin resolver after approval.
  Use the standalone JDK 25 counter in IntelliJ IDEA and OpenIDE.
  [Gradle milestones](gradle-plugin-plan.md#handoff-and-progress) ·
  [Plugin guide](snapshot/goldberry-gradle-plugin.md) ·
  [IDE plan](ide-plugin-plan.md) · [Verification](verification.md#gradle-application-and-ide-plugin-acceptance)
- **T-32. Private web-view storage.** Select an ephemeral store when the
  native view is created on WebKitGTK, WKWebView and WebView2.
  [ADR-0699](../book/src/adr/0699-a-page-signs-out-and-names-its-user-agent.md)
- **T-20. OS drag-out follow-ups.** X11 needs a drag image, cursor feedback
  and incremental transfer above the server's single-request limit.
  Wayland still misses custom-MIME-only offers on the app's own targets.
  [Drag-out plan](drag-out.md)
- **T-31. Browser target.** Owner review of the browser plan precedes the
  compiler spike. [Web target plan](web-target.md#8-status-and-log)

## Dependency maintenance

- **md4c.** Track the upstream inline and table parsing advisory. The build
  pins `v0.6.0`, and Goldberry's default Markdown dialect enables tables.
  [Upstream advisory](https://osv.dev/vulnerability/OSV-2022-126)

## System tray

- **Activation callback.** `tray-icon` runs actions on menu entries. The
  current SDL pin, 3.4.22, provides entry callbacks. Revisit `onActivate`
  when a released SDL provides `SDL_CreateTrayWithProperties` and its
  click callback properties. [Tray guide](../book/src/components/menus.md) ·
  [SDL releases](https://github.com/libsdl-org/SDL/releases)

## Content modules

- **Bar chart modes.** Horizontal and stacked bars remain candidates for
  `bar-chart`. [Chart scope](charts.md#3-dashboard-chart-scope)
- **Terminal.** A terminal needs a PTY capability backed by `forkpty` or
  `openpty` on Unix and ConPTY on Windows.
- **Large scientific plots.** Evaluate spatial indexing for pointer and
  viewport queries on large datasets. Record data provenance in the licence
  tooling if a future change bundles colour-scale tables.
  [Plot scope](content-widgets.md#4-scientific-plotting) ·
  [Plot verification](verification.md#scientific-plot-types-and-viewport)
- **T-23. PDF rendering.** Implement the optional AWT-free Java engine.
  Start with attachment thumbnails. Add positioned text and links before
  wiring `pdf-view`. [PDF engine plan](pdf-engine-plan.md)
- **Media playback.** Follow the codec coverage, hardware decode, frame
  transfer and streaming gaps in the [Media worklist](goldberry-media.md).
- **Media GPU sampling.** Decide whether default lavapipe's sampling
  warrants a shader change. [Parity check](verification.md#media-gpu-parity-on-linux)
- **New views and controls.** See the [content module proposals](content-modules-plan.md)
  and [widget expansion plan](widget-expansion-plan.md).

## Rendering and performance

- **M1's 60 fps resize target.** Improve Text resize performance on both
  XWayland and native Wayland. [Resize target](verification.md#desktop-frame-pacing)

## Platform and compositor

- **Wayland window decorations.** Recheck upstream libdecor support on
  Wayland-only desktops. GTK's plugin requires the JVM to run on the
  initial thread. [Platform checks](verification.md#platform-and-dependency-follow-up) ·
  [Linux backend decision](../book/src/adr/0086-x11-is-the-linux-default-for-now.md)
- **Mutter teardown crash.** The original crash was on GNOME Shell 46 under
  Ubuntu 24.04 with VirtualBox or vmwgfx. Investigation needs a current
  compositor and a reproducible case.
  [Original investigation](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/TODO.md#platform-compositor-and-ci)

## Build, artifacts and release

- **Hosted CI verification.** Confirm [Windows Media and the guest tests](verification.md#snapshot-141-on-windows)
  on Snapshot, including a Windows source cache hit. Verify the four Mac
  artifacts in a static archive rehearsal and [PIT resolution on Nightly](verification.md#snapshot-140-and-nightly-95).
- **Guest engine distribution.** Rehearse the [independent engine workflow](releasing.md#guest-engine-releases)
  on all three hosts. Check clean Linux installations, Mac distribution
  signing and notarization, source and notice coverage and public download
  with reviewed plugin pins. [Verification](verification.md#guest-engine-releases)
- **Managed guest builds.** Run the [packaged probe](../native/guest-engine/probe/README.md#run-the-packaged-worker)
  on an HVF-capable Apple Silicon Mac. Verify the signed launcher and
  [boot a prepared macOS VM](../native/guest-engine/probe/README.md#boot-a-prepared-vm).
  Confirm the first reset and Data volume finalization under HVF.
  Qualify a display and input path, then confirm Setup Assistant and
  guided account setup. [Second-boot evidence](verification.md#macos-second-boot-under-tcg)
  Provision the Linux x64 compiler independently of local Ubuntu packages.
  [Qualify accelerated ARM64 hosts](verification.md#linux-guest-accelerators)
  and target-specific dependency
  resolution for [automatic ARM64 builds](verification.md#linux-arm64-guest-builds).
  Qualify resource limits, additional target and aggregate tasks,
  provenance reports and ZIP packaging. Qualify reusable clean runtime images.
  Windows TPM, PE and Mach-O inspection choices remain open.
  [Linux x64 build](verification.md#managed-linux-x64-application-build) ·
  [Plan](gradle-plugin-building-plan.md#17-implementation-roadmap-and-work-packages) ·
  [Progress](gradle-plugin-progress.md#managed-guest-builds) ·
  [Verification](verification.md#ambrosia-firmware-and-macos-restore)
- **Native distributions.** Qualify the hosted ZIP matrix and a published
  tag. Verify static linking on Linux AArch64 and macOS AArch64 and qualify
  Windows archives with MSVC. Cover the Showcase and a live WebView page,
  then qualify packages on clean hosts and collect them from live
  runners. Test signed MSI upgrades, notarized DMGs and Apple Silicon JIT
  rendering. Qualify remote signing before enabling it for Windows and
  macOS. Add the remaining formats, exercise live cancellation,
  report application tests and more tool versions, and connect the IDE
  build views to the event stream.
  [Progress](gradle-plugin-progress.md) ·
  [Plan](gradle-plugin-plan.md#native-distributions) ·
  [Progress and logs](gradle-plugin-plan.md#build-progress-and-logs) ·
  [Verification](verification.md#native-distribution-acceptance)
- **Source documentation.** Review the Media specification citations
  reported by the [guide-link check](verification.md#static-analysis).

## On hold

Semantics remains part of widget behavior and application tests. Screen-reader
integration is on hold.
[ADR-0440](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## Answered

- **Linux guest backend selection.** Report TCG for emulated x64 builds
  and keep explicit KVM requests separate through provisioning and
  execution. [Verification](verification.md#linux-guest-accelerators)

- **Linux ARM64 guest tasks.** Prepare a separate Ubuntu disk, run the
  project's custom task with ARM64 tools, and check its receipt and ELF
  files on the host. [Verification](verification.md#linux-arm64-guest-builds)

- **Linux x64 guest ELF inspection.** Check the guest's staged libraries
  and returned distribution against the Ubuntu profile. Exercise the moved
  counter in a compiler-free VM.
  [Verification](verification.md#linux-x64-guest-elf-inspection)

- **Automatic Linux x64 application build.** Prepare or reuse a disk,
  stage the running plugin and Maven dependencies, package the app
  and return JUnit and smoke evidence from a single Gradle invocation.
  [Verification](verification.md#automatic-linux-x64-guest-builds)

- **[Showcase #9](https://github.com/DigitalSmile/goldberry/issues/9).**
  Keep **On this page** responsive during a highlight, align tooltips on
  scaled displays, fit long labels, refresh scaling on a Windows DPI change
  and keep the scroll thumb in place as it fades.
  [Live cursor scaling](verification.md#live-cursor-scaling) ·
  [GNOME title bar](verification.md#gnome-title-bar-scaling) ·
  [Verification](verification.md#showcase-card-navigation)

- **Managed Linux x64 application task.** Run the selected project task
  with its own Wrapper in a disposable guest. Check launcher selection,
  workspace boundaries and recursion prevention. Support classifier
  artifacts and single-output guest producers alongside local files.
  [Verification](verification.md#managed-linux-x64-application-build)

- **Local runtime library lookup.** Generate a target-specific descriptor
  from local declarations and resolve entries by logical name on the JVM
  and in the relocated native counter.
  [Verification](verification.md#native-library-descriptors)

- **Linux x64 cloud provisioning.** Acquire and verify a pinned Ubuntu
  Minimal disk. Install the local toolchain and agent through NoCloud,
  validate the compiler in the guest and publish a reusable overlay.
  [Verification](verification.md#linux-x64-cloud-image)

- **Independent engine release path.** Separate engine tags, package the
  worker and sources, check the handoff and resolve verified host archives
  in the Gradle user cache. [Verification](verification.md#guest-engine-releases)

- **Local Linux toolchain.** Cache the offline compiler image separately
  from application sources. Compile the counter and its FFM pair in
  a guest, run the native test and smoke-test the moved application in
  a compiler-free VM. Verify reuse after editing Java.
  [Verification](verification.md#linux-native-guest-counter)

- **Linux guest agent and workspace.** Run the project's Wrapper inside
  an offline Linux x64 guest, exercise a Goldberry JVM counter and return
  its application directory and smoke report.
  [Verification](verification.md#linux-guest-application-job)

- **Snapshot on one Mac.** The shared job passed and uploaded all four
  Apple Silicon artifacts in Snapshot 140, attempt 3.
  [Verification](verification.md#snapshot-140-and-nightly-95)

- **Snapshot artifact handoff.** All three optional libraries passed on
  the shared Mac. Windows libvpx passed the Perl configure step.
  [Snapshot 141](verification.md#snapshot-141-on-windows)

- **Private worker control.** Check the native ABI and capabilities,
  exercise controlled boot and shutdown, cancel one guest and verify its
  peer still responds. [Verification](verification.md#guest-worker-control)

- **macOS restore warning.** Locate the key-removal warning in the
  first-boot log and check the next boot independently. The log reports
  error code zero and separately records successful D-key revocation.
  The underlying cause and secure erasure remain unverified.
  [Investigation](verification.md#macos-second-boot-under-tcg)

- **macOS first boot under TCG.** Boot a separate copy with the packaged
  shared engine on Linux x64. Check the guest reset, restore finalization
  and APFS Data volume. [Verification](verification.md#macos-first-boot-under-tcg)

- **Prebuilt macOS images.** Check local files on demand and warn when
  creating a fresh image would contact Apple. Prepared a 64 GiB macOS
  27.3 disk and verified its APFS system version independently of first
  boot. [Verification](verification.md#local-macos-image-preparation)

- **VMApple firmware.** Enable the AES device, boot pinned Ambrosia
  through the packaged JDK 25 worker on Linux x64 and verify the
  [restore tool and first-boot fixtures](verification.md#ambrosia-firmware-and-macos-restore).

- **Packaged worker on Linux.** Relocate a JDK 25 app image and run x86
  and AArch64 guests through the bundled launcher, including concurrent
  restart checks. [Verification](verification.md#packaged-guest-worker)

- **Snapshot runner demand.** Share one Mac across the desktop and
  optional classifiers during publication. Keep independent checks for
  standalone module builds. [Verification](verification.md#apple-silicon-runner-capacity)

- **[Mouse clicks on scaled displays (#5)](https://github.com/DigitalSmile/goldberry/issues/5).**
  Reconcile the SDL window coordinates before converting them for hit testing.
  [Verification](verification.md#scaled-pointer-input)

- **Guest compiler and shared engine inputs.** Select a single native
  task owner per project, pin the candidate toolchain and reproduce the
  shared QEMU build. Check Linux x64 boot, shutdown, fresh restart and
  concurrent workers. [Verification](verification.md#managed-guest-toolchain-and-engine)

- **Qodana 161.** Keep the TAR and cache permission checks, use a primitive
  offline flag and diagnose a missing Native Build Tools options provider.
  [Verification](verification.md#qodana-161)

- **[Qodana import on PR #7](https://github.com/DigitalSmile/goldberry/pull/7).**
  Apply the Maven Central fallback to the included build and root plugin
  classpath. [Verification](verification.md#project-dependency-repository-order)

- **[Missing MSVC diagnostic (#6)](https://github.com/DigitalSmile/goldberry/issues/6).**
  Keep compiler lookup in Java so Gradle can report a missing `cl` even
  when no other compiler is installed. [Verification](verification.md#missing-msvc-diagnostic)

- **Snapshot and Qodana on `657fe56a`.** Keep formatter downloads out
  of native classifier tests, isolate version-sensitive Gradle console
  options, report installer artifacts through their owner and check
  checksum separators. [Verification](verification.md#snapshot-and-qodana-on-657fe56a)

- **Guest target filtering.** `--targets` selects dependencies of
  `goldberryDoctor` during task graph construction. Both Gradle DSLs reuse
  the configuration cache and leave guest producer tasks on the guest side.
  [Verification](verification.md#managed-guest-planning)

- **Single Gradle plugin.** Use `dev.goldberry.application` for both
  applications and libraries. Check that the standalone weaving marker
  and descriptor are absent from new publications.
  [Verification](verification.md#single-gradle-plugin-marker)

- **Plugin Portal preparation.** Give the application plugin one
  listing, reuse the Central JARs and verify the local handoff in
  Groovy and Kotlin. Show the integrated plugin in the guide.
  [Decision](snapshot/adr/0812-the-plugin-portal-reuses-the-central-release.md) ·
  [Verification](verification.md#gradle-plugin-portal-rehearsal)

- **Native build console.** Share terminal formatting between live runs
  and replay. Show elapsed times, transfer progress and output sizes.
  Record installer exits and distinguish hosted smoke checks from local
  skips. [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](verification.md#native-build-console-and-tool-events)

- **Classifier dependency downloads.** Separate HTML, Media and Vector
  Gradle cache keys and keep the macOS Media runner through the classifier
  and codec checks. Use the same Central-first order in local and CI builds.
  [Classifier checks](verification.md#snapshot-and-nightly-on-43553e93) ·
  [Repository checks](verification.md#project-dependency-repository-order)

- **Snapshot and Qodana on `930b5bcb`.** Check the installer staging
  directory by filesystem identity, preserve Markdown hard breaks without
  trailing whitespace and close each progress step in its completion handler.
  [Verification](verification.md#snapshot-and-qodana-on-930b5bcb)

- **Native build reports.** Record cache outcomes, compiler diagnostics
  and nested signing and hosted jobs under one ID per application build.
  Replay saved target events without running the compiler again.
  [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](verification.md#native-distribution-acceptance)

- **Windows and macOS installer tasks.** Select the host's MSI, DMG or
  DEB. Preserve the staged application through signing, verification and
  collection. Resolve private libraries and data inside an app bundle.
  [Guide](snapshot/goldberry-gradle-plugin.md#configure-native-installers) ·
  [Verification](verification.md#native-distribution-acceptance)

- **Native staging and Debian packages.** Assemble a runnable directory
  and build, optionally sign and verify DEBs. Collect multi-file Linux
  builds separately from single executables.
  [Guide](snapshot/goldberry-gradle-plugin.md#build-a-debian-package) ·
  [Verification](verification.md#native-distribution-acceptance)

- **Snapshot Media clock.** Check every virtual speaker step and a read
  during a refill. Preserve a pending seek target across older audio and
  video notifications.
  [Verification](verification.md#snapshot-media-clock)
- **Snapshot, Release and Nightly failures on `1b645898`.** Isolate the
  archive cache from TestKit's daemon, link Linux static archives with
  `librt` and retain benchmark model owners through their final read.
  [Verification](verification.md#december-13-ci-and-release-rehearsal)
- **Application resource placement.** Embedded, external and hybrid modes
  share the same loaders. A changed external stylesheet updates the
  relocated counter without a new executable.
  [Guide](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live) ·
  [Verification](verification.md#native-distribution-acceptance)
- **Static host linking.** The application plugin links verified archives
  and preserves Media and Vector layouts. Relocated Linux x64 executables
  passed without a writable temporary directory.
  [Guide](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable) ·
  [Verification](verification.md#native-distribution-acceptance)
- **Native archive production and dynamic host builds.** Release jobs
  build and attach ZIPs with checksums in the plugin. Dynamic executables
  load private libraries after relocation.
  [Runbook](releasing.md#native-release-archives) ·
  [Verification](verification.md#native-distribution-acceptance)
- **Pinned native archive downloads.** Numbered builds can resolve one
  GitHub Release asset and reuse verified ZIPs offline.
  [Task](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive) ·
  [Fixture checks](verification.md#native-distribution-acceptance)
- **Local native archive rehearsal.** The application plugin verifies and
  stages a selected archive with per-attempt logs.
  [Task](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive) ·
  [Verification](verification.md#native-distribution-acceptance)

[Git history](https://github.com/DigitalSmile/goldberry/commits/master/docs/TODO.md) keeps the record of resolved work.
