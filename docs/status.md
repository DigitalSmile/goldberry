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

- **CI.** The [Showcase and workflow checks](verification.md#ci-on-e74b30b8)
  cover smoke listener cleanup, Snapshot publication before cross-builds
  and serial Apple Silicon measurements in the nightly catalog.
- **Cross-compilation E2E.** All twelve foreign routes and four native
  controls [passed in one hosted run](verification.md#apple-silicon-e2e-allocation)
  after GitHub allocated the shared Apple Silicon runner. The
  [manual workflow](../native/cross/e2e/README.md) now also exercises
  three-target offline builds and the real Showcase. The [desktop checks](verification.md#cross-compilation-qualification)
  passed on Apple Silicon with CPU presentation and Metal, and in Linux
  x64 and ARM64 guests with CPU presentation and software Vulkan.
  Windows CPU presentation passed under Wine with the updated Media JAR.
- **Windows x64 host.** The Gradle plugin selects Linux x64, Linux ARM64
  and macOS ARM64 individually or together. All three Windows-built
  Counters [passed on hosted destinations](verification.md#apple-silicon-e2e-allocation)
  after the [TCP fix](verification.md#windows-host-tcp-hooks).
  Building all three in a single Windows invocation remains open.
  [Setup](snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64) ·
  [Verification](verification.md#windows-x64-host)
- **Multi-target builds.** On Linux x64, [one Gradle invocation](snapshot/goldberry-gradle-plugin.md#build-several-targets-together)
  can build all four desktop executables. On Apple Silicon, one
  invocation [built Windows x64 and both Linux Counters](verification.md#apple-silicon-to-windows-x64).
  Targets share catalog
  preparation and weaving. Each gets separate metadata, compiler files,
  logs and a staged distribution. [Verification](verification.md#multi-target-cross-compilation)
- **Apple Silicon host.** The [JVM and native Mac builds of Counter](verification.md#apple-silicon-gradle-control)
  passed offscreen after relocation on macOS 26.7.3. The plugin now
  builds [Linux ARM64](verification.md#apple-silicon-to-linux-arm64)
  and [Linux x64](verification.md#apple-silicon-to-linux-x64) applications
  in one invocation with Mac CE 25i6 and separate sysroots. A modular
  main, runtime probe and Counter passed under QEMU for each CPU.
  Both hosted Linux comparisons passed. Visible window checks remain open.
- **Cross-compilation.** The [plan](cross-compilation.md) covers Linux
  x64, Linux ARM64, Windows x64 and macOS ARM64. The [nightly workflow](verification.md#nightly-ce-manifests)
  published all 36 manifests for nine CE releases to GHCR, including
  the three older macOS ARM64 releases. The application plugin retrieved
  the ZIP anonymously and selected two CE versions offline.
  [Pinned signed catalogs](verification.md#signed-catalogs-and-linux-control)
  bind individual build directions to reviewed evidence. The
  [stable catalog rehearsal](verification.md#signed-catalog-updates)
  covered report selection, promotion, automatic refresh and recovery.
  [Qualification](catalog-qualification.md) joins the Counter, Showcase
  and supplemental reports before offline signing. The protected workflow
  rehearses and promotes an already signed digest.
  Production key distribution, live qualification jobs and the first
  signed publication remain open.
- **Linux cross-compilation.** The plugin selects the target JDK, FFM ABI,
  compiler and classifier for each direction with GraalVM CE 25i6.
  The [ARM64 probe and Counter](verification.md#linux-arm64-cross-build)
  ran under QEMU. The [reverse build](verification.md#linux-x64-cross-build)
  used an emulated ARM64 compiler and native x64 GCC. The x64 Counter
  passed after relocation on Linux x64. Physical ARM64 and visible
  Linux window checks remain open.
- **Windows cross-compilation.** The [Gradle Windows target](snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
  uses LLVM LLD and local Microsoft import libraries on Linux x64
  and [Apple Silicon](verification.md#apple-silicon-to-windows-x64).
  Both Gradle Counters passed the offscreen checks under Wine. The
  user confirmed that the [Linux-built distribution](verification.md#gradle-windows-and-macos-cross-builds)
  worked on Windows.
  The user [confirmed the standalone probe on Windows 11](verification.md#windows-link-without-docker).
  The probe digest and linker remain unknown.
- **Apple Silicon Counter.** Linux x64 compiled, linked
  and ad hoc signed the ARM64 Counter without an Apple SDK on Linux.
  The exact executable ran on Apple Silicon. File operations, offscreen
  rendering and a click in the visible window passed.
  The [Apple linker control](verification.md#apple-silicon-link-and-runtime-check)
  passed the file and offscreen click checks with the same input object.
  [Local runtime inspection](verification.md#local-runtime-drift-inspection)
  subsequently found Linux's poller policy in that object. The builder
  now selects Darwin defaults and checks the patched bytecode, reachable
  methods, image heap types and ARM64 instructions. The
  [extended smoke check](verification.md#apple-silicon-socket-and-reset-checks)
  covers loopback I/O on a virtual thread and Reset. The tester reported
  all checks passed and the app worked with the [updated launcher](verification.md#apple-silicon-launch-retry),
  which keeps the same executable across attempts. The
  [Gradle Mac target](snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64)
  uses the application's entry point. The user confirmed that the
  [Gradle distribution](verification.md#gradle-windows-and-macos-cross-builds) worked.
  [Workflow and risks](cross-compilation.md#what-can-drift) ·
  [Counter kit](../native/macos-cross/README.md) ·
  [Verification](verification.md#linux-link-without-an-apple-sdk)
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
  Meson upgrades. Hosted confirmation remains open.
  The [release rehearsal](verification.md#hosted-follow-up)
  still needs to check the static archives and single application marker.
- **Desktop performance.** Profile Text screen resizing and verify frame
  pacing across desktops. [Resize procedure](verification.md#compare-showcase-resize-traces)
- **Gradle and IDE tooling.** Applications and libraries use
  [one Gradle plugin](verification.md#single-gradle-plugin-marker)
  for catalogue generation and model weaving. Live native builds and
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
The Linux artifacts use the manylinux 2.28 glibc floor.
[CI matrix](verification.md#ci-matrix)

| Target | Runner | Core library |
|---|---|---|
| `linux-x64` | Ubuntu 24.04 with `manylinux_2_28_x86_64` | `libgoldberry.so` |
| `linux-aarch64` | Ubuntu 24.04 ARM with `manylinux_2_28_aarch64` | `libgoldberry.so` |
| `macos-aarch64` | macOS 15, with macOS 14 as the deployment floor | `libgoldberry.dylib` |
| `windows-x64` | Windows Server 2022 with MSVC | `goldberry.dll` |

On Windows, [`checkToolchain`](verification.md#missing-msvc-diagnostic) explains
how to make `cl` available and names the first alternative compiler it finds.
