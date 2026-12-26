# TODO

Open implementation work and decisions. See [Status](status.md) for current
capabilities and [Verification](verification.md) for outstanding checks.

## Downstream gaps

- **Cross-compilation E2E.** Run the [four profiles](../native/cross/e2e/README.md)
  with both selectors set to `all` on the same revision and digest.
  Verify the `macos-26` default and inspect each destination report.
  Record physical GPU results separately from software Vulkan.
  [Local checks](verification.md#cross-compilation-qualification) ·
  [Hosted checks](verification.md#ci-on-e74b30b8)
- **Cross-compilation.** Confirm [serial Mac measurements](verification.md#ci-on-e74b30b8)
  complete and verify [a fully cached run](verification.md#nightly-ce-manifests)
  leaves both registry tags unchanged. Qualify each foreign direction
  against a native control. Collect complete reports on real runners,
  distribute the production public key independently and rehearse live
  promotion and recovery with one [publisher](cross-compilation.md#moving-catalog).
  Provision reviewers for `toolchain-stable` and rehearse a reviewed
  [signed digest](catalog-qualification.md#rehearse-and-promote) before promotion.
  [Local checks](verification.md#signed-catalog-updates)
- **Windows x64 host.** Build the three [Unix targets](cross-compilation.md#windows-x64-host)
  from Windows CE 25i6 in a single Gradle run.
  Repeat with cached inputs and a project path containing spaces.
  Compare each relocated executable with its native control.
  [Verification](verification.md#windows-x64-host)
- **Windows x64 target.** Qualify [each linker](verification.md#windows-link-without-docker)
  on clean Windows x64 systems. Compare the [Linux-built](verification.md#gradle-windows-and-macos-cross-builds)
  and [Mac-built](verification.md#apple-silicon-to-windows-x64) Gradle Counters
  with a native build. Check the system time zone against a native
  Showcase control after the [Wine mapping diagnostic](verification.md#cross-compilation-qualification).
  Record binary hashes, OS and runtime versions, DLL loading,
  the Windows random source, foreign call state and visible button behavior.
  [Plan](cross-compilation.md#windows-x64)
- **Linux ARM64.** Run [the probe and Counter](verification.md#linux-arm64-cross-build)
  on physical Linux ARM64. Compare to a native build and record the OS,
  page size, glibc, CPU and visible actions. Run the [reverse build](verification.md#linux-x64-cross-build)
  on the same ARM64 machine and compare its output with a native x64 build.
  [Plan](cross-compilation.md#linux-arm64)
- **Apple Silicon host.** Extend the [hosted Linux comparisons](verification.md#apple-silicon-e2e-allocation)
  with visible window checks, page sizes, network interface selection
  and application-specific dependencies on ARM64 and x64.
- **Apple Silicon counter.** Compare the [multi-target Mac Counter](verification.md#multi-target-cross-compilation)
  with the [local control](verification.md#apple-silicon-gradle-control).
  Complete [version coverage](verification.md#apple-silicon-launch-retry)
  on macOS 14 and a current release. Record the OS version and visible **Reset**
  behavior. Check the JVM bundle and relocation of the separate
  shared-image bundle. Continue auditing
  provider and heap state beyond the tested operations. Run the new
  [ABI export and preflight](verification.md#macos-toolchain-drift)
  on a second matching CE JDK 25 pair. Compare virtual thread I/O,
  network interface selection and native library loading with a Mac build.
  [Verification](verification.md#apple-silicon-link-and-runtime-check)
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

- **Release rehearsal.** Verify the four Mac classifiers, all five macOS
  static inputs and seven release archives in the nonpublishing workflow.
  [Artifact checks](verification.md#apple-silicon-runner-capacity)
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
- **Source documentation.** Review the Media specification citations reported by the
  [guide-link check](verification.md#static-analysis).

## On hold

Semantics remains part of widget behavior and application tests. Screen-reader
integration is on hold.
[ADR-0440](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## Answered

- **Cross-build prerequisites.** Windows fixture cleanup passed. The
  published Media JAR registers both VPX widths and the hosted CE 25i6
  Mac measurement includes `lib/libnet.dylib`.
  [Evidence](verification.md#ci-on-e74b30b8)
- **Qualification tooling.** Added per-target dependency comparisons,
  cache replay, Showcase desktop and GPU checks, offline evidence assembly
  and guarded catalog staging and promotion.
  [Verification](verification.md#cross-compilation-qualification)
- **Fourth hosted E2E run.** Recovered the cancelled Mac job and
  reused all nine builds from Linux and Windows. Verified
  all twelve routes and four controls, including all Windows-built
  Counters and all three Mac uploads. [Results](verification.md#apple-silicon-e2e-allocation)
- **Third hosted E2E run.** Reproduced the Windows-built Linux socket
  failure and missing Mac poller evidence with the same initializer.
  Moved TCP provider initialization to the Unix destination.
  [Regression checks and local controls](verification.md#windows-host-tcp-hooks)
- **Second hosted E2E run.** Reproduced the Windows-only JNI dependency
  during Unix builds. Set provider order before analysis and grouped
  Mac-origin builds and the Mac comparison after three runner
  allocation failures.
  [Reproduction and local controls](verification.md#windows-host-provider-discovery)
- **First hosted E2E run.** Reviewed all jobs and annotations. Fixed
  the single-download lookup, Homebrew linker recognition, Windows
  Clang runtime selection and Windows-generated C header paths.
  [Reproductions and checks](verification.md#hosted-cross-compilation-e2e)
- **Linux ARM64 adapters.** Added [Windows and macOS targets](cross-compilation.md#linux-arm64-host)
  and verified [both split builds](verification.md#linux-arm64-host-and-end-to-end-ci).
- **Windows host setup.** Target selection, executable naming, long
  argument lists, Linux sysroot preparation and the Windows JVM checks
  for [all three Unix adapters](verification.md#windows-x64-host) are in
  place. [Individual Windows builds](verification.md#apple-silicon-e2e-allocation)
  passed on all three destinations.
- **Apple Silicon to Windows x64.** Added a Mac COFF link check and
  selected Windows providers. The main, probe and Counter
  [passed under Wine](verification.md#apple-silicon-to-windows-x64).
- **Apple Silicon to Linux x64.** The plugin built the x64 main and runtime
  probe and both Linux Counters. All four [passed under QEMU](verification.md#apple-silicon-to-linux-x64).
- **Snapshot and Qodana on `fb7fa602`.** Keep generated Meson state out of
  Media and Vector caches. Retain and release the catalog lock and check
  directive and report membership with typed sets.
  [Local evidence and hosted follow-up](verification.md#snapshot-and-qodana-on-fb7fa602)
- **Apple Silicon to Linux ARM64.** The plugin built a modular application
  and Counter on the Mac. Both [ran in a Linux ARM64 guest](verification.md#apple-silicon-to-linux-arm64).
- **Mac to Linux ARM64 linker.** The [C probe](verification.md#mac-to-linux-arm64-link-check)
  linked with glibc and zlib. Gradle checks the sysroot inputs and the resulting ELF.
- **Local Mac measurement.** The CE 25i6 [Gradle export](verification.md#apple-silicon-gradle-control)
  verified all 26 JDK inputs, including `lib/libnet.dylib`. Hosted refresh remains open.
- **Multi-target cross-compilation.** Select several local compiler
  targets with `goldberry.targets` and keep their outputs separate.
  [Verification](verification.md#multi-target-cross-compilation)
- **Signed updates.** Added automatic report selection, verified
  promotion and a daily consumer refresh with offline replay.
  [Verification](verification.md#signed-catalog-updates)
- **Windows and macOS Gradle targets.** Integrated both local linkers with
  the woven application and target metadata. The user confirmed both
  distributions worked. [Verification](verification.md#gradle-windows-and-macos-cross-builds)
- **Windows build without Docker.** Documented the [direct Linux workflow](../native/windows-cross/README.md#build-on-linux-without-docker)
  and recorded the [Windows confirmation and Linux replay](verification.md#windows-link-without-docker).
- **Local Windows link.** Used an offline Docker image with MSVC, Wine
  and the Windows SDK. Rebuilt Counter with the woven application JAR.
  The native probes and offscreen checks passed in the isolated runtime.
  [Verification](verification.md#windows-msvc-link-under-wine)
- **Windows provider symbols.** Stage the target SunMSCAPI provider and
  restore Winsock error capture. [Verification](verification.md#windows-provider-and-call-state)
- **Windows link preparation.** Package the control inputs with both
  objects and verify the PE inspector. Both JVM checks passed under Wine,
  including the Windows DLLs. [Verification](verification.md#windows-link-and-control-kit)
- **First Windows objects.** Generated AMD64 COFF on Linux x64 for the
  probe and Counter. Checked target measurements, JNI symbols, resources,
  relocations and unwind data. [Verification](verification.md#windows-x64-objects)
- **Linux ARM64 to x64 adapter.** Select the x64 JDK archives, file flag
  encodings, SysV FFM linker, native classifier and glibc loader. Both
  patch directions and the x64 C query comparison passed. The x64
  executable generated with the emulated ARM64 builder ran on Linux x64.
  [Verification](verification.md#linux-x64-cross-build)
- **First Linux ARM64 executable.** Linux x64 generated the ARM64 probe
  and Counter. Both passed after relocation under QEMU. The negative
  control exposed incorrect symlink handling with x64 file flags.
  [Verification](verification.md#linux-arm64-cross-build)
- **Apple Silicon launch retry.** The tester confirmed that all checks
  passed and the application worked. [Verification](verification.md#apple-silicon-launch-retry)
- **Sign and verify pinned catalogs.** Review individual build directions,
  authenticate all measurements and evidence and persist accepted revisions
  and withdrawals. [Verification](verification.md#signed-catalogs-and-linux-control)
- **Linux x64 reference build.** `goldberryCrossCompile` reuses the host
  build pipeline after checking the selected CE release and host tools.
  [Verification](verification.md#signed-catalogs-and-linux-control)
- **First nine-release catalog.** All 36 combinations passed. The plugin
  downloaded the catalog anonymously and selected two releases offline.
  [Verification](verification.md#nightly-ce-manifests)
- **Legacy macOS measurements.** CE 25.0.0 through 25.0.2 can supply the
  Darwin measurements in the POSIX file alone. The probe still checks the
  required markers and query sets. [Verification](verification.md#nightly-ce-manifests)
- **Multiple CE releases.** Discover every published CE 25+ release,
  keep its measurements separate and select the host's exact release
  from one ZIP. [Verification](verification.md#nightly-ce-manifests)
- **Windows measurement and first public catalog.** Windows ran under Bash,
  the other three targets reused measurements, and the plugin retrieved
  the catalog anonymously and offline. [Verification](verification.md#nightly-ce-manifests)
- **Prepare cross-compilation inputs.** Java and Gradle now collect CE
  candidate manifests, check installed host tools and retrieve pinned
  archives for selected targets. The nightly workflow and plugin share
  the anonymous GHCR reader. [Verification](verification.md#nightly-ce-manifests)
- **Check for host behavior locally.** The Counter build now rejects
  incorrect append and truncate flags, Linux poller defaults and known
  host provider implementations before handing off the object.
  [Verification](verification.md#local-runtime-drift-inspection)
- **Detect macOS toolchain drift before compiling.** Compared four Linux
  compilers against one Mac export. Added source and generated C checks,
  target file verification and a Darwin linker capability probe.
  [Verification](verification.md#macos-toolchain-drift)
- **Linux build and Apple Silicon execution.** Two LLVM links of the same
  object produced identical signed executables. The Linux output passed
  the Mac file and offscreen checks with its original signature. The user
  confirmed the visible counter responded to a click.
  [Verification](verification.md#linux-link-without-an-apple-sdk)
- **Single-executable Mac link and runtime.** The Linux-generated object
  linked on Apple Silicon with a 16 KiB-aligned heap. A relocated copy
  passed the Darwin provider, file and offscreen counter checks. The
  executable requires neither a separate Counter library nor a JVM.
  [Verification](verification.md#apple-silicon-link-and-runtime-check)
- **Measured Darwin executable object.** Linux x64 used the Apple Silicon
  export and the pinned target JDK to produce `counter.o` with `_main`.
  Inspection confirmed the corrected Darwin file flags and matched the
  static JNI references to the target manifests.
  [Verification](verification.md#measured-apple-silicon-executable-object)
- **Offline Mac builds.** The counter build and Darwin ABI export select
  a local GraalVM and report missing or incompatible compilers offline.
  [Verification](verification.md#apple-silicon-counter-prototype)
- **Darwin object generation on Linux.** An isolated GraalVM 25i6 builder
  emitted the woven counter as an ARM64 Mach-O object using provisional
  layout data. Inspection found the public entry, code, heap and relocations.
  [Verification](verification.md#apple-silicon-counter-prototype)
- **Apple Silicon native counter.** The user confirmed that the updated
  kit worked on macOS after the GraalVM CE 25.0.2 `linkToNative` failure.
  [Verification](verification.md#apple-silicon-counter-prototype)

- **Single-host matrix.** Linux x64 assembled the JVM counter for all
  four targets.
  [Verification](verification.md#single-host-build-matrix)

- **Hosted CI verification.** [Snapshot 145](https://github.com/DigitalSmile/goldberry/actions/runs/50460466346)
  on `f0b452f7` passed [Windows Media with a warm source cache](https://github.com/DigitalSmile/goldberry/actions/runs/50460466346/job/155698635674),
  the Media classifier jobs, shared Mac checks and snapshot publication.
  [Nightly 98](https://github.com/DigitalSmile/goldberry/actions/runs/50471746605/job/155734203595)
  ran PIT successfully on the same revision.

- **[Showcase #9](https://github.com/DigitalSmile/goldberry/issues/9).**
  Keep **On this page** responsive during a highlight, align tooltips on
  scaled displays, fit long labels, refresh scaling on a Windows DPI change
  and keep the scroll thumb in place as it fades.
  [Live cursor scaling](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#live-cursor-scaling) ·
  [GNOME title bar](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#gnome-title-bar-scaling) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#showcase-card-navigation)

- **Local runtime library lookup.** Generate a target-specific descriptor
  from local declarations and resolve entries by logical name on the JVM
  and in the relocated native counter.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-library-descriptors)

- **Snapshot on one Mac.** The shared job passed and uploaded all four
  Apple Silicon artifacts in Snapshot 140, attempt 3.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-140-and-nightly-95)

- **Snapshot artifact handoff.** All three optional libraries passed on
  the shared Mac. Windows libvpx passed the Perl configure step.
  [Snapshot 141](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-141-on-windows)

- **Snapshot runner demand.** Share one Mac across the desktop and
  optional classifiers during publication. Keep independent checks for
  standalone module builds. [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#apple-silicon-runner-capacity)

- **[Mouse clicks on scaled displays (#5)](https://github.com/DigitalSmile/goldberry/issues/5).**
  Reconcile the SDL window coordinates before converting them for hit testing.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#scaled-pointer-input)

- **Native task ownership.** The two-project fixture exercised one
  native compiler plugin per application on Linux x64.
  [Verification](verification.md#native-task-ownership)

- **Qodana 161.** Diagnose a missing Native Build Tools options provider.
  [Qodana 162](https://github.com/DigitalSmile/goldberry/actions/runs/50482691358/job/155767991455)
  passed on `30d2dcda`.

- **[Qodana import on PR #7](https://github.com/DigitalSmile/goldberry/pull/7).**
  Apply the Maven Central fallback to the included build and root plugin
  classpath. [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#project-dependency-repository-order)

- **[Missing MSVC diagnostic (#6)](https://github.com/DigitalSmile/goldberry/issues/6).**
  Keep compiler lookup in Java so Gradle can report a missing `cl` even
  when no other compiler is installed. [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#missing-msvc-diagnostic)

- **Snapshot and Qodana on `657fe56a`.** Keep formatter downloads out
  of native classifier tests, isolate version-sensitive Gradle console
  options, report installer artifacts through their owner and check
  checksum separators. [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-and-qodana-on-657fe56a)

- **Single Gradle plugin.** Use `dev.goldberry.application` for both
  applications and libraries. Check that the standalone weaving marker
  and descriptor are absent from new publications.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#single-gradle-plugin-marker)

- **Plugin Portal preparation.** Give the application plugin one
  listing, reuse the Central JARs and verify the local handoff in
  Groovy and Kotlin. Show the integrated plugin in the guide.
  [Decision](snapshot/adr/0812-the-plugin-portal-reuses-the-central-release.md) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#gradle-plugin-portal-rehearsal)

- **Native build console.** Share terminal formatting between live runs
  and replay. Show elapsed times, transfer progress and output sizes.
  Record installer exits and distinguish hosted smoke checks from local
  skips. [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-build-console-and-tool-events)

- **Classifier dependency downloads.** Separate HTML, Media and Vector
  Gradle cache keys and keep the macOS Media runner through the classifier
  and codec checks. Use the same Central-first order in local and CI builds.
  [Classifier checks](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-and-nightly-on-43553e93) ·
  [Repository checks](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#project-dependency-repository-order)

- **Snapshot and Qodana on `930b5bcb`.** Check the installer staging
  directory by filesystem identity, preserve Markdown hard breaks without
  trailing whitespace and close each progress step in its completion handler.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-and-qodana-on-930b5bcb)

- **Native build reports.** Record cache outcomes, compiler diagnostics
  and nested signing and hosted jobs under one ID per application build.
  Replay saved target events without running the compiler again.
  [Guide](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)

- **Windows and macOS installer tasks.** Select the host's MSI, DMG or
  DEB. Preserve the staged application through signing, verification and
  collection. Resolve private libraries and data inside an app bundle.
  [Guide](snapshot/goldberry-gradle-plugin.md#configure-native-installers) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)

- **Native staging and Debian packages.** Assemble a runnable directory
  and build, optionally sign and verify DEBs. Collect multi-file Linux
  builds separately from single executables.
  [Guide](snapshot/goldberry-gradle-plugin.md#build-a-debian-package) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)

- **Snapshot Media clock.** Check every virtual speaker step and a read
  during a refill. Preserve a pending seek target across older audio and
  video notifications.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#snapshot-media-clock)
- **Snapshot, Release and Nightly failures on `1b645898`.** Isolate the
  archive cache from TestKit's daemon, link Linux static archives with
  `librt` and retain benchmark model owners through their final read.
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#december-13-ci-and-release-rehearsal)
- **Application resource placement.** Embedded, external and hybrid modes
  share the same loaders. A changed external stylesheet updates the
  relocated counter without a new executable.
  [Guide](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)
- **Static host linking.** The application plugin links verified archives
  and preserves Media and Vector layouts. Relocated Linux x64 executables
  passed without a writable temporary directory.
  [Guide](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)
- **Native archive production and dynamic host builds.** Release jobs
  build and attach ZIPs with checksums in the plugin. Dynamic executables
  load private libraries after relocation.
  [Runbook](releasing.md#native-release-archives) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)
- **Pinned native archive downloads.** Numbered builds can resolve one
  GitHub Release asset and reuse verified ZIPs offline.
  [Task](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive) ·
  [Fixture checks](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)
- **Local native archive rehearsal.** The application plugin verifies and
  stages a selected archive with per-attempt logs.
  [Task](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive) ·
  [Verification](https://github.com/DigitalSmile/goldberry/blob/30d2dcda385f8f119d1071e19d00bc693f9c0dc6/docs/verification.md#native-distribution-acceptance)

[Git history](https://github.com/DigitalSmile/goldberry/commits/master/docs/TODO.md) keeps the record of resolved work.
