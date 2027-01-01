# Status

The stable release is [2026.3](https://github.com/DigitalSmile/goldberry/releases/tag/v2026.3).
Development targets `2026.4-SNAPSHOT`. See [TODO](TODO.md) for implementation
work, [Verification](verification.md) for open checks, and the
[release staging manifest](snapshot/README.md) for queued guide changes and
decisions.

| Area | State | Details |
|---|---|---|
| Foundation and desktop runtime | JDK 25, two backends and four published native targets | [Architecture](ARCHITECTURE.md), [native artifacts](#native-artifacts) |
| M1 desktop resize | The 60 fps target remains open | [Desktop frame pacing](verification.md#desktop-frame-pacing) |
| Widgets, style and desktop shell | KDL and CSS, keyboard and pointer input, menus, overlays, forms, charts and data views | [Component guide](../book/src/components/index.md) |
| GPU | GPU composition on supported devices, canvas rendering, ray tracing and upscaling | [GPU guide](../book/src/components/gpu.md) |
| Optional content | HTML and Markdown, emoji, media, capture, SVG, spelling, scientific plots and TeX formulas | [Module map](ARCHITECTURE.md#optional-modules) |
| PDF viewer | Design accepted. The first implementation milestone is an attachment thumbnail from the optional AWT-free Java engine. | [Engine plan](pdf-engine-plan.md), [ADR-0765](snapshot/adr/0765-pdf-pages-are-interpreted-in-java.md) |
| Accessibility | Semantics tree used by widgets and application tests. Platform screen-reader bridge on hold. | [ADR-0440](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md) |

## Current development

- **WALA compiler.** The [delivery checklist](compiler-plan.md#delivery-checklist)
  tracks compiler, runtime and application milestones. The
  [package map](compiler-plan.md#compiler-responsibilities) covers WALA
  analysis and LLVM emission. All 60 [comparison objects](verification.md#compiler-emission-refactor)
  matched byte for byte. The [compiler](../compiler/README.md) emits independent
  kernels with static initialization and bounded `int[]` tables. The
  [managed entry](../compiler/runtime/README.md#managed-arrays) allocates
  arrays on an application heap and publishes references to the collector.
  [One ABI guard](verification.md#runtime-abi-guard) now protects runtime
  imports on all six targets. [Automatic scalar FFM downcalls](verification.md#automatic-ffm-downcalls)
  passed with linked symbols and runtime lookup in both global and
  confined arenas. The four published targets used Goldberry and libpng.
  Both musl targets used test libraries.
  [QR multiplication and forced collection](verification.md#qr-and-managed-arrays)
  passed on Linux x64 and ARM64 with GNU and musl, macOS ARM64 and Windows x64.
  QR and Lottie scaling each matched Java for all 65,536 byte pairs.
  The [Java SE 25 and LLVM 21 comparison](compiler-semantics.md)
  identifies 55 compiler changes and 44 runtime changes in scope. The
  [coverage tables](compiler-jvm.md) include all JVM opcodes and Java SE modules.
  [ADR-0895](snapshot/adr/0895-goldberry-owns-java-execution.md) assigns
  Java execution to Goldberry. The [reuse assessment](compiler-reuse.md)
  covers all 122 active items. [Typed native calls](verification.md#native-call-options)
  worked without libffi or JDK native libraries in a Linux x64 probe.
  R4 includes an [open AsmJit comparison](verification.md#asmjit-adapter-comparison)
  for runtime signatures and callbacks without user data.
  The [JDK survey](verification.md#independent-compiler-reuse)
  analyzed 147,268 bodies. [Static calls into `java.base`](verification.md#static-jdk-calls)
  now include declaring initializers. All six targets matched HotSpot
  for 65,536 rotations each and preserved primitive class identity across workers.
  [Array copies and clones](verification.md#array-copy-and-clone) passed
  on the same hardware, including overlap, partial reference copies
  and collection during cloning.
  [Class mirrors](verification.md#class-mirrors) preserve identity across
  literals, runtime queries and successive workers on all six targets.
  [Narrow primitive storage and calls](verification.md#narrow-primitive-values)
  matched HotSpot on the same targets. [Floating-point arithmetic and
  conversions](verification.md#floating-point-values) matched 2,720 results
  per target in each of four caller rounding modes. [Objects and
  dispatch](compiler-plan.md#compiler-and-libraries) are next.
  [Entry walks](verification.md#semantic-inventory) missed both counter
  actions and the Showcase startup callbacks. [Root liveness](verification.md#managed-reference-lifetimes)
  covers normal and exceptional paths. [Custom exceptions, stack traces
  and protected static accesses](verification.md#throwables-and-application-state)
  passed on all six targets. Successive workers share class state within
  one application. [Concurrent mutation](compiler-runtime-plan.md#r3-java-threads-and-a-shared-heap)
  and [general library calls](compiler-plan.md#expansion-after-the-qr-kernel) remain open.
  The [allocation and GC plan](compiler-gc-plan.md) starts with
  [measuring the current collector](verification.md#compiler-memory-management)
  before testing per-allocation storage choices.

- **Text alignment.** The font-book renderer uses the scaled CSS line
  for layout and drawing. [ADR-0867](snapshot/adr/0867-layout-and-paint-share-the-text-line.md)
  covers mixed-size baselines, control height and percentage padding.
  [Alignment checks](verification.md#text-alignment)
- **Default Nord themes.** [Controls and workflows](snapshot/guide/default-theme.md)
  cover constrained labels, scaled forms, composited feedback, dialog
  defaults and explicit table styling. Showcase keeps the example cards
  visible with notes open or closed and includes a Journey planner.
  [Visual and behavior checks](verification.md#default-theme-acceptance)
- **Media benchmarks.** The [4K media benchmark](verification.md#4k-media-frame-preparation)
  passed on all five formats, including I420A conversion.
- **Library and file ownership.** [Classifier cleanup](snapshot/adr/0861-application-migrations-preserve-jdk-behavior.md#process-owned-paths)
  keeps libraries and their sidecars available for repeated loads.
  Globally mapped DLLs can remain on disk after Windows shutdown hooks run.
  [Generated drag files](drag-out.md#file-lifetime) survive delayed reads.
  The Showcase plays microphone clips entirely in memory.
- **Showcase navigation.** The card highlight lets clicks reach other chips
  and controls. Tooltips wrap at their final width and scroll thumbs fade
  at their current position. The Windows backend refreshes display scaling
  while the window is open. On GNOME with XWayland, Goldberry asks Mutter
  to refresh a [stale title bar](verification.md#gnome-title-bar-scaling).
  [Verification](verification.md#showcase-card-navigation)
- **Pointer input.** The SDL backend maps pointer and drop positions into
  the frame's logical pixels on scaled displays. The [cursor](verification.md#live-cursor-scaling)
  follows display scale changes without waiting for motion.
  [Verification](verification.md#scaled-pointer-input)
- **Build verification.** The [Snapshot and Qodana fixes](verification.md#snapshot-and-qodana-on-fb7fa602)
  passed local checks. Media and Vector reuse source checkouts across
  Meson upgrades. Both [native build tasks](verification.md#media-and-vector-build-inputs)
  track the generated CMake and Ninja files. Hosted confirmation remains open.
  The [release rehearsal](verification.md#hosted-follow-up)
  still needs to check the static archives and single application marker.
- **Desktop performance.** Profile Text screen resizing and verify frame
  pacing across desktops. [Resize procedure](verification.md#compare-showcase-resize-traces)
- **Gradle and IDE tooling.** The [application plugin JAR](verification.md#single-plugin-jar)
  includes catalogue generation, model weaving and the weaver CLI. It
  requires Gradle 9.1.0 or newer running on JDK 25 or newer.
  The [optional compiler block](snapshot/goldberry-gradle-plugin.md#goldberry-settings)
  defaults to GraalVM. It builds executables on the host. Other destinations
  use hosted runners or portable JVM distributions.
  [Compiler settings checks](verification.md#gradle-compiler-settings)
  cover both Gradle DSLs. Live native builds and
  [replay](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs)
  show target progress, download counts, installer exits, smoke checks
  and output sizes in [plain and rich modes](verification.md#native-build-console-and-tool-events).
  The [Plugin Portal rehearsal](verification.md#gradle-plugin-portal-rehearsal)
  stages the application marker with the Central JARs. Portal validation
  and first publication await a public release and publisher credentials.
  The [Linux x64 rehearsal](verification.md#native-task-ownership)
  runs native applications and tests with GraalVM Native Build Tools in
  one project while another keeps Goldberry's compiler.
  The [local library descriptor](verification.md#native-library-descriptors)
  lets the JVM and a moved native executable resolve the same logical
  name.
  The [single-host check](verification.md#single-host-build-matrix)
  packaged four JVM ZIPs and a combined ZIP on Linux x64.
  Qualify the remaining desktops and collect builds from live runners.
  The IDE build view, wizard,
  launch configurations and preview still need implementation.
  [Gradle plan](gradle-plugin-plan.md) · [IDE plan](ide-plugin-plan.md) ·
  [Acceptance criteria](verification.md#gradle-application-and-ide-plugin-acceptance)
- **Native distributions.** Release jobs assemble four dynamic and three
  static ZIPs with checksums in the plugin. Local Native Image builds can
  ship libraries beside the executable or link them into it. The static
  counter and optional modules passed relocation on Linux x64. Application
  assets can stay embedded or ship separately. Changing an external
  stylesheet restages it without relinking. `nativeDistribution` stages
  a movable directory. The plugin builds DEBs on Linux and has new
  MSI and DMG tasks for Windows x64 and Apple Silicon. Installer signing
  and [package collection](snapshot/goldberry-gradle-plugin.md#collect-native-packages)
  still need qualification on live builders.
  [Progress](gradle-plugin-progress.md) ·
  [Acceptance](verification.md#native-distribution-acceptance)
- **Downstream integration.** The [remaining requests](gaps/goldberry-gaps-plan.md#open-work)
  cover drag and drop, private web storage, PDF thumbnails and a browser
  target. [Desktop verification](verification.md#downstream-desktop-verification)
- **New components.** See the [widget proposals](widget-expansion-plan.md)
  and [optional content modules](content-modules-plan.md).

## Native artifacts

Core, Media, HTML and Vector each ship a classifier for every target.
Linux release jobs check every Goldberry shared library for
glibc requirements through 2.28.
The WebView shim uses a pinned libc sysroot with the Ubuntu WebKitGTK SDK.
WebKitGTK and its dependencies still come from the destination.
Live WebView pages passed on x64 and ARM64 with Mesa and Xvfb. All
eight classifier JARs passed local checks. The hosted rebuild
verified the glibc ceiling for ten libraries and the three live page
probes on each architecture.
The ELF link rejects unresolved C++ runtime calls.
[CI matrix](verification.md#ci-matrix)

| Target | Runner | Core library |
|---|---|---|
| `linux-x64` | Ubuntu 24.04 with `manylinux_2_28_x86_64` | `libgoldberry.so` |
| `linux-aarch64` | Ubuntu 24.04 ARM with `manylinux_2_28_aarch64` | `libgoldberry.so` |
| `macos-aarch64` | macOS 15, with macOS 14 as the deployment floor | `libgoldberry.dylib` |
| `windows-x64` | Windows Server 2022 with MSVC | `goldberry.dll` |

On Linux, [`checkToolchain`](verification.md#linux-pipewire-headers) gives
the package install command and explains how to use local headers.
On Windows, [`checkToolchain`](verification.md#missing-msvc-diagnostic) explains
how to make `cl` available and names the first alternative compiler it finds.
