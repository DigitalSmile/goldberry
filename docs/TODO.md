# TODO

Open implementation work and decisions. See [Status](status.md) for current
capabilities and [Verification](verification.md) for outstanding checks.

## WALA compiler

Track completed and open milestones in the [delivery checklist](compiler-plan.md#delivery-checklist).

- Measure [allocation and collection costs](compiler-gc-plan.md), prototype
  lifetime-based storage and qualify the selected collector on all six
  targets. [Production checks](verification.md#compiler-memory-management)
- Coordinate [concurrent heap access](compiler-runtime-plan.md#r3-java-threads-and-a-shared-heap)
  before admitting overlapping workers. Extend throwable text to general
  managed strings, handle explicitly replaced traces and cover missing
  constructor edges with intervening local writes.
  [Current checks](verification.md#throwables-and-application-state)
- [Close application reachability](compiler-changes.md#f-input-and-verification).
  Account for the counter commands and Showcase startup callbacks missing
  from the [first entry walks](verification.md#semantic-inventory) before
  estimating the two smoke tests.
- Extend [array support](verification.md#narrow-primitive-values) to
  `long`, `float`, `double`, general references and multiple dimensions.
  Cover non-array cloning and identity hashes.
  Track dynamically supplied classes under
  [L12](compiler-changes.md#l-loading-linking-and-initialization).
- Extend [scalar FFM downcalls](verification.md#automatic-ffm-downcalls)
  to data segments with bounds, alignment, mutability, byte order,
  lifetime and thread checks. Add shared arenas and linker options.
- Generalize [objects and dispatch](compiler-plan.md#expansion-after-the-qr-kernel)
  beyond throwable classes.
- Qualify [adapters and callbacks](compiler-runtime-plan.md#native-calls),
  aggregates and platform calling conventions.
  [Linux x64 comparison](verification.md#native-call-options)
- [Evaluate optional AsmJit adapters](compiler-runtime-plan.md#optional-asmjit-adapters)
  against the [precompiled baseline](verification.md#asmjit-adapter-comparison).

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

- **Automatic FFM downcalls.** [ADR-0903](snapshot/adr/0903-foreign-calls-keep-their-java-signature-and-library-lifetime.md)
  covers fixed scalar calls, linking and per-arena symbol caching.
  [Hardware checks](verification.md#automatic-ffm-downcalls) used real
  Goldberry and libpng libraries on the published targets and fixtures on musl.
- **Floating-point values.** [ADR-0902](snapshot/adr/0902-java-controls-the-floating-point-environment.md)
  covers precision, rounding, NaN payloads and math imports.
  [Direct and managed runs](verification.md#floating-point-values)
  passed on all six targets.
- **Narrow primitive values.** [ADR-0901](snapshot/adr/0901-narrow-values-use-int-operands.md)
  covers field and array stores, Java argument passing and declared
  narrow returns. [Raw bytecode and worker checks](verification.md#narrow-primitive-values)
  passed on all six targets.
- **Class mirrors.** [ADR-0900](snapshot/adr/0900-class-mirrors-belong-to-the-compiled-module.md)
  covers canonical identity, names, loaders and modules for the compiled
  types. [All six targets](verification.md#class-mirrors) passed the
  literal and runtime queries across workers and collections.
- **Runtime ABI versioning.** [ADR-0894](snapshot/adr/0894-link-native-services-through-a-small-c-abi.md)
  keeps one versioned guard and a host query for stable service names.
  [Link and hardware checks](verification.md#runtime-abi-guard)
- **Array copy and clone.** [ADR-0899](snapshot/adr/0899-arrays-retain-their-component-type.md)
  covers primitive overlap, checked reference copies and shallow clones.
  [Hardware checks](verification.md#array-copy-and-clone)
- **Static JDK calls.** [ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md)
  covers Java bodies, declaring initializers and native leaves.
  [Six hardware targets](verification.md#static-jdk-calls) ran the
  original `Integer.rotateLeft` and the extended worker state fixture.
- **Compiler organization.** The [package map](compiler-plan.md#compiler-responsibilities)
  separates input preparation, analysis, module setup and method emission.
  [Comparison and tests](verification.md#compiler-emission-refactor)
- **Application state and throwable objects.** [ADR-0898](snapshot/adr/0898-applications-own-state-and-java-failures.md)
  covers successive workers, custom checked and unchecked exceptions,
  traces, messages, causes and suppression. Protected static reads and
  writes now reach their handlers. [Native checks](verification.md#throwables-and-application-state)
- **Exceptional paths and worker state.** [ADR-0897](snapshot/adr/0897-managed-classes-live-on-the-worker.md)
  extends root tracking to handlers and pending throwables. Static
  values and initialization failures survive calls on one worker.
  [Native checks](verification.md#worker-state-and-exception-handling)
- **Managed reference lifetimes.** The [normal control flow analysis](compiler-runtime-plan.md#r2-root-lifetime-exceptions-and-class-state)
  retires dead references at collection points. [Pressure tests](verification.md#managed-reference-lifetimes)
  cover array return values, loop aliases and invocation-local static tables.
- **Static initialization and QR tables.** [Initializer discovery](compiler-plan.md#1-find-the-required-initializers)
  keeps the exported entry separate from analysis roots. [Scalar initialization](compiler-plan.md#2-execute-scalar-initialization)
  and [bounded arrays](compiler-plan.md#3-compile-the-qr-tables) matched every
  QR product. [Native comparisons](verification.md#qr-and-managed-arrays)
- **Managed allocation from LLVM.** [R1](compiler-runtime-plan.md#r1-first-allocation-from-llvm)
  publishes generated frames and runs [KeepAlive](compiler-plan.md#first-managed-call)
  under [forced collection on six targets](verification.md#qr-and-managed-arrays).

- **Independent compiler reuse.** [ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md)
  records the [target scope](compiler-plan.md#target-boundary). [All 122 active items](compiler-reuse.md)
  have a reuse recommendation. [Survey and native probes](verification.md#independent-compiler-reuse)

- **Calling LLVM from a Java host.** HotSpot and GraalVM Native Image
  called the same scalar object on Linux x64. The direct binding worked
  after moving the executable. [Host probes](verification.md#compiler-host-reuse)

- **Java SE 25 versus LLVM 21.** The [comparison](compiler-semantics.md)
  separates the [implementation checklist](compiler-changes.md) from
  [instruction, metadata and API coverage](compiler-jvm.md).
  [Inventory checks and graph survey](verification.md#semantic-inventory)

- **Native runtime kernel.** The [linked C17 host](verification.md#native-runtime-kernel)
  runs a WALA object on a libuv worker. Native tests exercise collection
  and worker shutdown with rpmalloc.

- **Native integer kernels.** WALA supplies the call graph and SSA.
  LLVM emits an object that [links without runtime libraries](verification.md#wala-compiler).

- **Text alignment.** The [shared line metrics](snapshot/adr/0867-layout-and-paint-share-the-text-line.md)
  align numbers and units, controls and editor feedback. The label,
  wrapping, scaling, percentage padding and Showcase regressions are in
  [verification](verification.md#text-alignment).
- **Default theme review.** Implemented [F1–F16](goldberry-default-theme-design-review.md#implementation)
  across the two Nord themes, widgets and Showcase. Restored the stock
  surface and border on Showcase cards.
  [Acceptance evidence](verification.md#default-theme-acceptance)
- **Linux desktop dependencies.** [Linux CI](verification.md#ci-matrix)
  checks the glibc 2.28 ceiling for release libraries and exercises live
  WebView pages with software rendering on x64 and ARM64.
- **4K media benchmark.** [All five formats](verification.md#4k-media-frame-preparation)
  passed after following the queue's conversion choice for I420A.
  The [repository repeat](verification.md#repository-benchmark-repeat)
  passed all 62 cases with the opt-in libraries.

- **Media and Vector build inputs.** The [cache-switch test](verification.md#media-and-vector-build-inputs)
  shows that a new dependency location triggers installation and a
  repeated build remains up to date.

- **Application and library lifetimes.** [ADR-0861](snapshot/adr/0861-application-migrations-preserve-jdk-behavior.md)
  records the version encoding, seeded shuffle, logging stream, foreign
  holder index, in-memory microphone playback, classifier extraction and
  protection for edited or replaced [drag files](drag-out.md#file-lifetime).
- **Linux source builds.** Documented how to make PipeWire development
  headers visible to Gradle and CMake. [Checks](verification.md#linux-pipewire-headers)

- **Gradle compiler settings.** Moved the native settings and target list
  into the [optional compiler block](snapshot/goldberry-gradle-plugin.md#goldberry-settings).
  Retired GraalVM cross-compilation, its catalog and qualification jobs.
  [Verification](verification.md#gradle-compiler-settings) ·
  [Previous results](https://github.com/DigitalSmile/goldberry/blob/ed13dab185d66495e76be9ad62dd2b453a148906/docs/verification.md#cross-compilation-qualification)
- **Snapshot and Qodana on `fb7fa602`.** Keep generated Meson state out of
  Media and Vector caches.
  [Local evidence and hosted follow-up](verification.md#snapshot-and-qodana-on-fb7fa602)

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

- **One plugin JAR.** Ship the weaver in `goldberry-gradle-plugin` and
  remove the separate project, BOM entry and publication.
  [Decision](snapshot/adr/0865-the-gradle-plugin-contains-the-weaver.md) ·
  [Verification](verification.md#single-plugin-jar)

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
