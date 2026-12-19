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
- **Guest plugin inspections.** [Qodana 161](verification.md#qodana-161)
  flagged permission checks, a boxed flag and a nullable Gradle property.
  The plugin validates the options provider before checking the launcher.
- **Build verification.** The [Snapshot and Qodana checks](verification.md#snapshot-and-qodana-on-657fe56a)
  on `657fe56a` caught rate-limited formatter downloads and seven
  high-severity findings. Media and Vector classifier jobs now run their
  native suites directly. The Java build retains the full static checks.
  Both Linux x64 classifier suites and the pinned Qodana scan passed locally.
  [Project and plugin dependencies](verification.md#project-dependency-repository-order)
  use Maven Central first and Google's mirror second by default.
  [Snapshot 140 and Nightly 95](verification.md#snapshot-140-and-nightly-95)
  led to explicit Perl installation for Windows Media, a second download
  attempt for macOS artifacts and mirror-first resolution for Nightly PIT.
  [Snapshot 141](verification.md#snapshot-141-on-windows) passed all four
  Mac checks. Windows Media now rebuilds against the current headers,
  and guest tests respect reserved Windows filenames. Hosted Windows
  verification, Nightly PIT and the
  [release rehearsal](verification.md#december-13-ci-and-release-rehearsal)
  remain open.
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
  The [guest engine workflow](releasing.md#guest-engine-releases) uses
  separate `guest-engine-*` tags. The plugin can verify and cache a local
  host archive. [Release checks](verification.md#guest-engine-releases)
  and published plugin pins are pending.
  [Managed guest planning](gradle-plugin-progress.md#managed-guest-builds)
  checks target selection, Wrapper inputs and runtime library declarations
  with [`goldberryDoctor`](verification.md#managed-guest-planning).
  The [Linux x64 rehearsal](verification.md#managed-guest-toolchain-and-engine)
  runs native applications and tests with GraalVM Native Build Tools in
  one project while another keeps Goldberry's compiler. A separate
  [packaged FFM probe](verification.md#guest-worker-control) checks a
  versioned native ABI and can start, query, stop and cancel minimal
  x86 and AArch64 guests independently on Linux x64. The
  [Linux job](verification.md#linux-guest-application-job) runs an offline
  multi-project build in a disposable Linux x64 VM. Its Java agent runs
  the project's Wrapper and returns a smoke-tested JVM counter and report.
  The [native counter](verification.md#linux-native-guest-counter) built
  twice with the same GraalVM and GCC image. Both executables ran with
  their two libraries in a clean guest. A [NoCloud installer](verification.md#linux-x64-cloud-image)
  now prepares a reusable Linux x64 disk from a pinned Ubuntu base and
  trusted local tools. The [local library descriptor](verification.md#native-library-descriptors)
  lets the JVM and a moved native executable resolve the same logical
  name. [`goldberryBuildLinuxX64`](verification.md#automatic-linux-x64-guest-builds)
  prepares the Ubuntu disk and stages the running plugin and Maven
  dependencies. The offline Wrapper runs tests and assembles a JVM or
  native distribution. Applications can supply smoke arguments or a
  [custom task](verification.md#managed-linux-x64-application-build).
  Each job gets separate logs and results. The [Linux x64 ELF checks](verification.md#linux-x64-guest-elf-inspection)
  validate staged libraries and returned distributions. The per-job
  `linux-elf.txt` lists dependencies, loader paths and version requirements.
  [Linux ARM64](verification.md#linux-arm64-guest-builds) adds separate
  preparation and custom build tasks on Linux x64. The worker checks
  the guest architecture before transferring project files. The emulated
  build produced an AArch64 executable that ran in a clean ARM64 VM.
  [Linux guest accelerators](verification.md#linux-guest-accelerators)
  are selected per target. Linux x64 guests can use KVM. Both Linux
  targets default to TCG and require explicit permission for emulation.
  Other targets and aggregate execution remain open. The
  [VMApple check](verification.md#macos-first-boot-under-tcg) booted
  macOS 27.3 (26C62) under software emulation on Linux x64. The guest
  reset and the restore tool finalized the Data volume on a copy of the
  [prepared disk](verification.md#local-macos-image-preparation).
  On a [second boot](verification.md#macos-second-boot-under-tcg)
  WindowServer and loginwindow started. The captured display showed
  only the boot progress bar. The doctor warns when a prebuilt image
  is missing. The signed Apple Silicon worker, interactive setup,
  macOS provisioning and application builds on macOS remain open.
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
