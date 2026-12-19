# Verification

Use this file for outstanding checks and repeatable verification procedures.
When a check stays open, record the revision, environment, command, result
and the capability needed to finish it.
[Testing](testing.md) covers test design and troubleshooting.

- [Open verification](#open-verification)
- [Build, CI and release](#build-ci-and-release-verification)
- [Feature acceptance](#feature-acceptance)
- [Documents and audio](#document-views-and-ui-sound-checks)
- [GPU](#gpu), [Media](#media) and [Vulkan AV1 hardware decoding](#vulkan-av1-hardware-decoding)
- [Desktop integrations](#downstream-desktop-verification)
- [Design and web-view checks](#design-and-web-view-checks)

## Open verification

### Hosted follow-up

- **Gradle plugin publication.** Verify the [single application marker](#single-gradle-plugin-marker) in the hosted
  rehearsal and in clean consumers of Central snapshots and the numbered
  release. After the release, validate the application listing with the
  [Plugin Portal workflow](releasing.md#gradle-plugin-portal) and confirm
  public resolution. [Local rehearsal](#gradle-plugin-portal-rehearsal) ·
  [Plugin checks](#gradle-application-and-ide-plugin-acceptance)
- **CodeQL.** Reconcile the 79 tracked findings in
  `build/reports/codeql/document-sound-follow-up.sarif` with the hosted
  branch by rule and file. Compare the same commit and analysis category.
  [Reproduction](testing.md#codeql-and-github-code-scanning)
- **Dependencies.** Check pixel output and audio decoding separately
  before adopting the candidate libyuv and minimp3 revisions.

### Desktop frame pacing

- **M1, 60 fps Text resize.** Profile the draw phase at the matched
  sizes on Linux. At 60 Hz, the median paint times for 138 common
  transitions were 32.0 ms on XWayland and 48.9 ms on native Wayland.
  Both exceed the 16.7 ms frame budget. Repeat the 60 Hz measurements
  on macOS and Windows. [Capture procedure](#compare-showcase-resize-traces) ·
  [Timing method](snapshot/adr/0779-resize-timings-compare-acknowledged-size-transitions.md)
- **Power and occlusion.** Measure cadence for occluded macOS and X11
  windows. Confirm that Wayland keeps rendering when occlusion information
  is unavailable. Check the 30 Hz SDR animation cap on macOS Low Power
  Mode, Windows battery saver and GNOME's power-saver profile.
  [Energy and selection notes](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/energy-and-selection.md)

### Platform and dependency follow-up

- **Wayland decorations.** Recheck upstream libdecor before taking on a new
  launcher or client-side decorations. A C launcher confirmed the GTK
  plugin's initial-thread requirement. Forced Wayland needs `libdecor-0-dev`
  at build time and some desktops need the Cairo plugin at runtime.
  [Linux backend decision](../book/src/adr/0086-x11-is-the-linux-default-for-now.md) ·
  [libdecor build](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0083-on-gnome-wayland-libdecor-is-not-a-fallback.md) ·
  [GTK thread evidence](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0084-the-gtk-plugin-cannot-decorate-a-jvms-window.md)
- **Mutter teardown.** Reopen on a current compositor with a reproducible
  upstream case. The original disconnect crash was in GNOME Shell 46's
  client-destruction callback under Ubuntu 24.04 with VirtualBox or vmwgfx.
  [Original investigation](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/TODO.md#platform-compositor-and-ci)
- **JVM launch on macOS.** Exercise `-XstartOnFirstThread` through Gradle's
  run task on a macOS desktop. The packaged image presents frames in CI.
  [First-thread decision](../book/src/adr/0039-macos-needs-the-first-thread.md)
- **FFM layout coverage.** Check constants alongside struct layout and
  calling-convention probes on the applicable targets.
  [FFM binding decision](../book/src/adr/0010-hand-written-ffm-bindings.md) ·
  [Struct upcall test](../book/src/adr/0017-proving-the-struct-by-value-upcall.md)
- **Native Image reachability.** If packaging breaks a screen on macOS or
  Windows, compare runner-generated tracing output with checked-in metadata.
  The bounded image smoke test exercises the default launch.
  [Native Image guide](../book/src/native.md) ·
  [Showcase CI](../.github/workflows/showcase.yml)
- **md4c.** Before changing the `v0.6.0` pin, confirm the upstream fix for
  the inline and table parsing advisory. Add regression coverage for both
  paths. [Upstream advisory](https://osv.dev/vulnerability/OSV-2022-126)

### Screen-reader bridge on hold

If platform integration resumes, check toast announcements, links and
landmarks, per-cell names, text and picker values, and the two-axis colour
picker. The semantics tree continues to support widget behavior and tests.
[Accessibility decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## Build, CI and release verification

Use JDK 25. Record the commit, platform, native library or classifier, and
any capability skips. Use the [testing runbook](testing.md) for writing tests,
diagnostics and reproducing analysis runs.

### Build and test selection

Run the Java-only checks and verify any touched native lane separately.
For an offline build, populate the asset cache with the pinned fonts and
icons first. [Asset preparation](../book/src/adr/0033-assets-are-fetched-and-compiled-not-committed.md)

```sh
./gradlew build checkLicenses checkMarkdown -Pgoldberry.skipNative=true
./gradlew test testCodeCoverageReport -Pgoldberry.skipNative=true \
    -Pgoldberry.nativeImage=true -Pgoldberry.coverage.both=true
```

A painted suite should skip when the native library is missing. Check that
path explicitly after changing a renderer-dependent test.

```sh
./gradlew test --continue -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/nonexistent/libgoldberry.so
```

To run the SDL GPU tests, use a video driver that can make a GPU device.
The Linux runner uses `offscreen` with lavapipe. `dummy` is suitable for
a module-path smoke launch using CPU presentation.

```sh
./gradlew :native:libgoldberry:gpuTest :optional:gpu:gpuTest \
    -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true
./gradlew :example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
```

Run the module-path launch after changing module exports, services,
resources or the Gradle binding pipeline. This checks JPMS encapsulation
under the application launch.

Run the native suites with the target platform library and the applicable
required flags. Verify the corresponding layout stamp and classifier for
each affected ABI. The Camera and Showcase live tests run in sequence when
they share a device.
[Native test commands](testing.md#14-native-layer)

Use a fresh headless backend per test launch. With no renderer, confirm the
non-rendering checks still run and painter-dependent checks skip.

Run the included-build `./gradlew :build-logic:test` after changing the build,
release scripts or documentation. It covers the guide, source documentation,
decision log, module layout, licensing, publication and site. `BookMarkupTest`
in `:example` inflates guide samples against the real catalogue.

### Widget development checks

For widget changes, cover markup registration, catalogue and runnable guide
examples, focus and keyboard operation, semantic names and roles, and the
light and dark states that change appearance. Check theme contrast where
affected. Verify that rebuilds preserve element state under the same key and
that bound model changes reach the widget. Add or update the applicable
behavior and rendering tests and Showcase examples.
[Core widget development](core-widgets.md) ·
[Screen-reader bridge status](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

### CI matrix

| Lane | Workflow | Checks |
|---|---|---|
| Java-only | [Linux](../.github/workflows/linux.yml) | Build, licences and Markdown, then woven tests and aggregate coverage |
| Per-platform | [Linux](../.github/workflows/linux.yml), [macOS](../.github/workflows/macos.yml), [Windows](../.github/workflows/windows.yml) | Native build and verification, ABI probes, widget and raster tests. Linux verifies Wayland through Weston and GPU on lavapipe. macOS runs Metal GPU and DMG tests. Windows runs the live tray suite and builds an MSI with WiX. |
| Native optional libraries | [Media](../.github/workflows/media.yml), [Vector](../.github/workflows/vector.yml) and [HTML](../.github/workflows/html.yml) | Build and test classifiers on all four targets. Publishing shares the desktop Mac for the [artifact checks](#apple-silicon-runner-capacity). Standalone jobs retain their own Mac. Media and Vector also run sanitizer lanes. |
| Native Showcase | [Showcase](../.github/workflows/showcase.yml) | Verify embedded libraries, present frames while resizing and package the three desktop executables. Runs on tags or on dispatch |
| Repository analysis | [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml) | Separate static analysis scans |
| Nightly | [Nightly](../.github/workflows/nightly.yml) | PIT mutation testing, SpotBugs reports and benchmarks when relevant inputs change. Dispatch can run the workflow on demand |
| Packaging | [Snapshot](../.github/workflows/snapshot.yml), [Release](../.github/workflows/release.yml), [Publish](../.github/workflows/publish.yml) | Run the library verification matrix and stage or publish the complete artifact set |
| [Native release archives](releasing.md#native-release-archives) | Release tag or dispatch | Build four dynamic and three static ZIPs. Link probes on Linux x64, Linux AArch64 and macOS AArch64. Verify ZIPs against the plugin manifest. Only a tag attaches the files to the draft. |
| [Guest engine releases](#guest-engine-releases) | [Guest engine release](../.github/workflows/guest-engine-release.yml) | Linux x64, Linux ARM64 and macOS ARM64. Verify the extracted worker and handoff. Only a matching engine tag creates a draft. |
| Pages | [Pages](../.github/workflows/pages.yml) | Check site and book scripts, guide links and the assembled deployment |

Start with the failed test's check annotation, then read the job log and
artifacts for the matching lane.

For reflective and woven binding, run separate Gradle invocations. Weaving
rewrites class files in place. The Showcase lane also loads the libraries
and presents 300 frames during a resize in the GraalVM native image.
[CI diagnostics](testing.md#windows-ci-diagnostics)

### Qodana 161

2026-12-19, Linux x64, Temurin 25.0.5.1 and Gradle 9.9.3.
On `f0b452f7`, [Snapshot 145](https://github.com/DigitalSmile/goldberry/actions/runs/50460466346),
[Nightly 98](https://github.com/DigitalSmile/goldberry/actions/runs/50471746605)
and [CodeQL 69](https://github.com/DigitalSmile/goldberry/actions/runs/50460466204)
passed. The [Qodana job](https://github.com/DigitalSmile/goldberry/actions/runs/50460466278/job/155698634892)
reported seven new high-severity findings. The annotation gave the gate
failure. Checked the artifact digest and read all seven SARIF locations.

- The USTAR reader and cache use binary permission masks. Extraction
  and reuse share one owner-execute check. Linux preparation unboxes
  the offline flag once. A missing Native Build Tools options provider
  now fails with the task path. The profile and baseline are unchanged.
- Reproduced the [pinned scan](testing.md#reproduce-a-hosted-run-locally)
  on `f0b452f7` with build `263.8789`, the tracked baseline and
  `--air-gapped`. Mounted the cached Gradle distribution and modules.
  With Docker networking disabled, served the public `/api/versions`
  response on container loopback for startup. The local and hosted
  reports matched all seven high findings and both totals of 108 new
  and 190 unchanged moderate findings.
- Tested the isolated patch on `64e92b69` with `./gradlew --offline
  -Pgoldberry.skipNative=true :native:gradle-plugin:test` filtered to
  `HostedArtifactsTest`, `GuestEngineTest`, `PrepareLinuxX64Test` and
  `NativeBuildToolsTest`, plus `:native:gradle-plugin:validatePlugins
  checkMarkdown`. All 67 tests passed. The first compile caught use of a
  project-only property lookup. Switched to the Gradle task API.
- Repeated the full offline scan of the isolated patch. Build `263.8789`
  imported 86 modules. The gate passed with zero new high or critical
  findings, 108 new moderate findings and 190 unchanged findings.
  Confirm on the next hosted run after pushing.

### Snapshot 141 on Windows

2026-12-17, [Snapshot 141](https://github.com/DigitalSmile/goldberry/actions/runs/49987102025)
on `6738b309`. Checked both failure annotations and job logs.
The [shared Mac](https://github.com/DigitalSmile/goldberry/actions/runs/49987102025/job/154081664423)
passed desktop, Media, Vector and HTML. The three standalone Mac jobs
skipped as intended. Windows failures blocked Media classifier tests
and publication.

- [Windows Media](https://github.com/DigitalSmile/goldberry/actions/runs/49987102025/job/154081664535)
  passed configure with Perl. It restored [Snapshot 140's cache](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612/job/153558836634)
  after the UCRT64 headers changed from `r598` to `r777`. Make still
  required [the removed header](https://github.com/mingw-w64/mingw-w64/commit/a795908f586b82df18835961dc7027a0e5fc599c)
  `_mingw_secapi.h` for `vpx_decoder.c.o`.
- Reproduced on Linux x64 with a CMake 4.2.3 external project for libvpx
  1.17.0 and a simulated header merge. Ran `cmake -S . -B build -G Ninja`
  and `cmake --build build --target libvpx`. The old build failed with
  the same missing header. Restored only `*-src` and
  `*/src/*-stamp/*-git*.txt` with the upstream offline. CMake reused the
  checkout, regenerated dependencies and installed `libvpx.a`.
- [Windows desktop](https://github.com/DigitalSmile/goldberry/actions/runs/49987102025/job/154081664748)
  failed two `GuestDoctorTest` fixtures that tried to create
  [a reserved device name](https://learn.microsoft.com/en-us/windows/win32/fileio/naming-a-file),
  `aux.img.trimmed`. Both tests still run on Windows. The doctor reports
  the missing file there. Other hosts also check a complete image.
- `actionlint .github/workflows/*.yml` passed with 1.7.12. The new cache
  test failed against the original workflow.
- In an isolated checkout with Temurin 25.0.5.1 and Gradle 9.9.3, ran
  `./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test
  :native:gradle-plugin:test :native:gradle-plugin:check --continue`.
  All 496 build-logic tests and 230 plugin tests passed, including all
  six guest doctor cases. The 17 skips cover publication fixtures,
  release archives and platform installers. `checkLicenses checkMarkdown`
  passed with the same settings.

**Open.** Confirm both jobs on hosted Windows and repeat Windows Media
with a warm source cache. Check the three Media classifier jobs.

### Snapshot 140 and Nightly 95

2026-12-17, Linux x64. Inspected job logs and public check annotations.
The local changes follow `a8e3ac55`. The hosted runs below used earlier commits.

- [Snapshot 140, Windows Media](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612/job/154067556433)
  on `2df7059d` failed at libvpx 1.17.0 configure line 202. The UCRT64
  shell lacked Perl. The workflow now installs the MSYS2 `perl` package.
  Reproduced the missing-Perl error with the pinned configure script,
  a restricted PATH and `--target=x86_64-win64-gcc`. With Perl present,
  extracted the SHA-256-checked Ubuntu MinGW-w64 packages into a private
  directory. Configured the same Windows target with the Media decoder
  flags and built `libvpx.a` with `make -j3`. MinGW `objdump -f` found
  158 PE x64 objects. `nm --defined-only` found both VP8 and VP9 decoder
  entry points. The Linux x64 build passed too. The new workflow test
  failed before the package was added and passed afterward.
- [Mac attempt 2](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612/job/153606720987)
  uploaded HTML artifact `17027019432` and listed it, then failed to
  download that ID. [Attempt 3](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612/job/154067556318)
  passed all four Mac checks and the run listed all four Mac artifacts.
  The [shared action](../.github/actions/macos-classifier/action.yml)
  now retries a failed transfer once with the exact upload ID.
  `actionlint` 1.7.12 passed all workflows and the composite steps in
  a temporary workflow. Parsed the composite YAML, ran `bash -n` on its
  scripts and exercised retry cleanup with and without partial output for
  all three modules. [Artifact decision](snapshot/adr/0804-macos-verifies-optional-libraries-on-the-build-runner.md)
- [Nightly 95, mutation testing](https://github.com/DigitalSmile/goldberry/actions/runs/49824894247/job/153517121104)
  on `e1ab4ec9` failed to resolve all 16 PIT configurations after Central
  returned HTTP 429. A parent POM still depended on the disabled repository.
  A Gradle fixture with two local Maven endpoints reproduced this failure.
  With `-Pgoldberry.mirrorFirst=true` it passed both the Central 429 case
  and a mirror 429 with Central available. A fresh PIT resolution through
  Google's mirror produced the same SHA-256 values for all 15 JARs as
  the warm cache. [Repository decision](snapshot/adr/0797-gradle-handles-dependency-download-retries.md)
- On the checkout, resolved all 16 `pitest` configurations offline
  with an init script that checked repository order and both formerly
  missing libraries. Ran `:common:pitest :widgets:pitest --continue`
  with `-Pgoldberry.mirrorFirst=true -Pgoldberry.skipNative=true` and
  `-Dgoldberry.native.library=<local linux-x64 libgoldberry.so>`.
  Common had no matching mutations. Widgets completed all 1,879
  mutations. PIT reported 1,300 killed, 12 timed out, 434 survived and
  133 uncovered. Gradle succeeded.
- Temurin 25.0.5.1 and Gradle 9.9.3, private cache,
  `--offline -Pgoldberry.skipNative=true`. Ran `:build-logic:test --rerun
  :native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
  :native:libgoldberry:checkPinnedRefs checkLicenses checkMarkdown --continue`.
  495 build-logic tests and 230 plugin tests passed. The 17 skips cover
  staged consumers and checksums, installer hosts and the optional counter.
  The two Python suites in `native/guest-engine` and `probe/macos` passed
  21 and 43 tests. `probe/run.sh` and the packaged TCG worker passed the
  native fixture, payloads and blank-media firmware check.

**Open.** Confirm the static archive rehearsal and the full Nightly
mutation sweep. [Snapshot 141](#snapshot-141-on-windows) exercised the
new Windows and Mac steps.

### Apple Silicon runner capacity

On 2026-12-16, [Snapshot 139](https://github.com/DigitalSmile/goldberry/actions/runs/49815769737)
on `e1ab4ec9` requested four Apple Silicon runners. HTML ran. The
[desktop](https://github.com/DigitalSmile/goldberry/actions/runs/49815769737/job/153484519177),
[Media](https://github.com/DigitalSmile/goldberry/actions/runs/49815769737/job/153484519312)
and [Vector](https://github.com/DigitalSmile/goldberry/actions/runs/49815769737/job/153484519424)
check annotations reported hosted arm64 capacity constraints. No runner
started a step in those three jobs. Publication skipped. The previous
[Linux x64 job](https://github.com/DigitalSmile/goldberry/actions/runs/49758893590/job/153292547629)
on `079f03b1` hit Maven Central HTTP 429 while compiling build logic.
The [same lane](https://github.com/DigitalSmile/goldberry/actions/runs/49815769737/job/153489383110)
passed on `e1ab4ec9`.

The [publishing workflow](../.github/workflows/publish.yml) now assigns
the optional Apple Silicon builds to the desktop job. The
[shared action](../.github/actions/macos-classifier/action.yml) retains
each upload, download, classifier test and requested static archive.
The [decision](snapshot/adr/0804-macos-verifies-optional-libraries-on-the-build-runner.md)
also covers standalone runs and reruns.

The working tree based on `4883b775` passed the following checks on
Linux x64 with Temurin 25.0.5.1+2, Gradle 9.9.3 and a private offline cache.

- Ran `actionlint` 1.7.12 over the workflows and checked the composite
  steps in a temporary workflow. Both scripts passed `bash -n`.
  Exercised the module and target combinations, invalid arguments,
  failure propagation and paths with spaces using command stubs.
  `bash .github/scripts/build-optional.sh html linux-x64` with the
  cached litehtml source and `GOLDBERRY_STATIC_ARCHIVES=ON` built the
  shared adapter, static archive and link probe.
- Ran `bash .github/scripts/verify-optional.sh` for each of `html`,
  `media` and `vector` with staged Linux x64 classifiers. All seven
  classifier tests passed. Media passed 2,135 main tests and 1,369
  without GPU. Vector passed 317. The 138 skips cover other platforms,
  unavailable configurations and sanitizer lanes. The first Media GPU
  run found no display. Repeated `:optional:media:gpuTest --rerun` with
  the matching core library, [offscreen lavapipe](#media-gpu-parity-on-linux)
  and a required device. All 19 tests passed.
- Ran `:build-logic:test --rerun` with all 492 tests passing, including
  42 publishing checks. `:native:libgoldberry:checkPinnedRefs`,
  `checkLicenses`, `checkMarkdown` and `git diff --check` passed.

On `2df7059d`, [Snapshot 140](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612)
requested a single Mac and skipped the three standalone Mac jobs. All
28 jobs that started passed. The [desktop job](https://github.com/DigitalSmile/goldberry/actions/runs/49836667612/job/153558835386)
could not acquire an Apple Silicon runner, so publication skipped.

**Open.** Verify on a hosted Snapshot that one Mac completes the desktop
and all three classifier checks. Confirm the Maven job receives all four
targets for each library. On the next nonpublishing Release dispatch,
check all five macOS static inputs and the final seven archives.
The single Mac still requires GitHub capacity.

### Missing MSVC diagnostic

On December 16, 2026, a temporary copy of `native/libgoldberry/build.gradle`
using `NativeTarget.byId('windows-x64')` in place of `NativeTarget.host()`
reproduced [#6](https://github.com/DigitalSmile/goldberry/issues/6) at
`b8e0539d` with and without `cc`. After the fix, the task gave MSVC setup
instructions, named the first available override in `cc`, `gcc`, `clang`
order and passed when `cl` resolved.

Linux x64, JDK 25 and Gradle 9.9.3 passed 486 tests without skips and both
checks below. The host check initially lacked PipeWire headers. The rerun
used `PKG_CONFIG_PATH` with unpacked `libpipewire-0.3-dev` and `libspa-0.2-dev`.

```sh
./gradlew :build-logic:test :native:libgoldberry:checkToolchain checkMarkdown \
    -Pgoldberry.skipNative=true --offline
```

Open on Windows with CMake and Ninja installed. Run
`./gradlew :native:libgoldberry:checkToolchain -Pgoldberry.cl=C:/missing/cl.exe`
in Git Bash. Expect failure with the Native Tools Command Prompt and
`vcvars64.bat` instructions, plus `Found instead` only for an available alternative.

### Snapshot and Qodana on 657fe56a

The [Snapshot run](https://github.com/DigitalSmile/goldberry/actions/runs/49740545543)
passed 31 jobs. Only [Linux x64 Media](https://github.com/DigitalSmile/goldberry/actions/runs/49740545543/job/153231068906)
failed. Publication skipped. The log and public annotations show that
Central returned HTTP 429 for `palantir-java-format` and its SPI JAR at
2.103.0 during `:optional:media:spotlessJava`. The
[repository fallback](#project-dependency-repository-order) cannot switch
artifact hosts after metadata selection. Vector previously encountered
[the same failure](#snapshot-and-nightly-on-43553e93).

Media and Vector now run their [native suites](testing.md#14-native-layer)
on each classifier. The full Java build still runs formatting, Javadoc,
benchmark compilation and static analysis before publication.
[Download policy](snapshot/adr/0797-gradle-handles-dependency-download-retries.md)

The [Qodana run](https://github.com/DigitalSmile/goldberry/actions/runs/49740545469)
reported seven new high-severity findings and 103 new moderate findings.
The public annotations and SARIF agreed. The installer reports the
finished file through the owner of the progress scope. Two small console
helpers isolate the incubating Gradle APIs for colored output and the
Unicode preference. The latter still checks the Gradle version first.
The Plugin Portal checksum pattern explicitly requires two spaces.
The inspection profile, severity thresholds and baseline are unchanged.

Local verification used Linux x64, Temurin 25.0.5.1 and Gradle 9.9.3.

- Verified the SHA-256 digests of the Linux x64 Media, Vector and core
  archives from that run. In a private Gradle cache missing both affected
  JARs, `:optional:media:spotlessJava --rerun --no-build-cache --offline`
  failed on exactly those two downloads. Compared the original `check`
  graphs with the new commands and parsed both workflows to verify that
  the macOS, Linux and Windows steps use the same command per module.
- Ran both [classifier commands](testing.md#14-native-layer) together
  with task-scoped `--rerun`, `--offline` and `--no-build-cache` in
  that same cache. Media passed 2,135 main tests, 1,369 without the GPU
  module and both classifier tests. The two suites skipped 60 and 77
  cases respectively. Vector passed 317 main tests and both classifier
  tests. Its sanitizer-only case skipped. The first Media GPU run had no
  device. Ran [offscreen lavapipe](#media-gpu-parity-on-linux) with
  the downloaded core and Media libraries and GPU support required.
  All 19 tests passed.
- With a complete private cache, ran `./gradlew --offline
  -Pgoldberry.skipNative=true :build-logic:test --rerun
  :native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
  :native:gradle-plugin:jar :optional:media:spotlessCheck
  :optional:vector:spotlessCheck checkLicenses checkMarkdown
  :native:libgoldberry:checkPinnedRefs`. All checks passed. 485
  build-logic tests and 223 plugin tests passed. The same 17 optional
  cases skipped as in [guest planning](#managed-guest-planning).
- Loaded the plugin JAR in a standalone Groovy build and replayed one
  progress event with `goldberryReplayBuild --build-id=<UUID>
  --console=colored --configuration-cache`. Gradle 9.2.0 rendered ASCII.
  Gradle 9.9.3 rendered ASCII with `--console-unicode=disable`, then
  rendered Unicode with `--console-unicode=enable` on cache reuse.
- Ran the [Qodana reproduction](testing.md#reproduce-a-hosted-run-locally)
  with `jetbrains/qodana-jvm-community:2026.3`, `--air-gapped` and the
  tracked baseline. The first import stalled downloading the Wrapper.
  Mounted a private cache at `/data/cache` with the Gradle distribution
  and dependencies under `gradle/`. The scan passed. Both reports used
  build `263.8789`, 86 modules and 77 source folders. The local report
  includes guest planning. It had zero new high or critical findings,
  118 new moderate findings and 192 unchanged moderate findings.
- **Open.** Verify the next hosted Snapshot and Qodana runs, including
  the other classifier platforms and the downstream publication job.

### Project dependency repository order

On 2026-12-16, the [Qodana job](https://github.com/DigitalSmile/goldberry/actions/runs/49751377734/job/153263377205)
on `3e1836b3` and its [rerun](https://github.com/DigitalSmile/goldberry/actions/runs/49751377734/job/153266188262)
failed during Gradle import.
The Plugin Portal redirected the Maven Publish plugin and JaCoCo POM
requests to Central, which returned HTTP 429. Neither run reached inspection.

On Linux x64 with JDK 25 and Gradle 9.9.3, the included build failed the
new repository order test before the fix. With the updated settings, three
loopback repositories returned 429 from Central, served both fixture POMs
and JARs from the mirror, and served a Portal-only fixture from the Portal.
A separate composite build confirmed that the root plugin classpath needs
the same fallback after the included build compiles.

`./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test --rerun
checkMarkdown :native:libgoldberry:checkPinnedRefs checkLicenses` passed all
488 tests without skips and all three checks. The disconnected scanner
required a Cloud API version check at startup. Verify the scan in the
[PR checks](https://github.com/DigitalSmile/goldberry/pull/7/checks).

On 2026-12-15, exercised Gradle 9.9.3 with Temurin 25 and two loopback
Maven repositories in an isolated build. The root build now declares
Maven Central first and Google's mirror second on every invocation.
[Repository decision](snapshot/adr/0797-gradle-handles-dependency-download-retries.md)

An init script checked the evaluated project repository URLs in order and
confirmed both require HTTPS. Ran `:build-logic:test --rerun checkMarkdown
:native:libgoldberry:checkPinnedRefs` and the [Vector check](testing.md#14-native-layer)
offline on Linux x64 with the installed library. All 459 build-logic tests,
317 Vector tests and two classifier tests passed. The sanitizer-only case
skipped. Hosted verification remains open.

To repeat the failure cases, serve a valid POM and JAR from the second
repository. Have the first return 404 or 429 for the POM, then repeat with
a valid POM and the same failures for the JAR. Use distinct coordinates
for each case and check the request log. Missing metadata fell through to
the second repository. After repeated 429 responses for metadata,
`allowInsecureContinueWhenDisabled` enabled the same fallback. Once the
first repository served a POM, Gradle did not request the JAR from the
second repository on either failure.

### Snapshot and Nightly on 43553e93

The [Linux x64 Vector job](https://github.com/DigitalSmile/goldberry/actions/runs/49372281255/job/151949790257)
failed before tests when Maven Central returned HTTP 429 for 12 Spotless
dependencies. Vector and [HTML](https://github.com/DigitalSmile/goldberry/actions/runs/49372281255/job/151953778483)
restored the same Gradle home. The previous [HTML job](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151904726083)
had saved it after running only the classifier test. The three optional
native workflows now have distinct job IDs. The initial Vector-only
mirror trial below preceded the [shared repository order](#project-dependency-repository-order).

GitHub's annotations reported Arm64 runner capacity constraints for
[macOS](https://github.com/DigitalSmile/goldberry/actions/runs/49372281255/job/151948034740),
[Media](https://github.com/DigitalSmile/goldberry/actions/runs/49372281255/job/151948035730)
and [Nightly](https://github.com/DigitalSmile/goldberry/actions/runs/49379457913/job/151973921749).
None started a step. The [Nightly rerun](https://github.com/DigitalSmile/goldberry/actions/runs/49379457913/job/152351091535)
acquired a runner and passed. Media now [retains its macOS runner](snapshot/adr/0804-macos-verifies-optional-libraries-on-the-build-runner.md)
for verification. The initial jobs still need GitHub capacity. Confirm the
new cache keys, Apple Silicon checks and downstream publication on the next
Snapshot run.

Local reproduction used Linux x64, Temurin 25.0.5.1, Gradle 9.9.3 and
isolated Gradle caches. Checked the Linux x64 artifact ZIPs against
the SHA-256 digests from the failed Snapshot run before extracting them.

- Ran the [Vector classifier command](testing.md#14-native-layer) with
  `--info`. 317 tests and two classifier tests passed. The sanitizer-only
  case skipped. Excluded all 12 affected JARs from a second cache and ran
  `:optional:vector:spotlessJava --rerun :optional:vector:spotlessJavaCheck
  --rerun --no-build-cache --info` with the mirror first in that trial.
  Gradle downloaded all 12 from the mirror. Each matched the corresponding
  cached Central artifact byte for byte.
- Ran `:optional:media:check -Pgoldberry.skipNative=true
  -Pgoldberry.media.required=true -Pgoldberry.media.libdir=<artifact-directory>
  -Pgoldberry.platform.required=true` offline. 2,135 main tests, 1,369
  without GPU and two classifier tests passed. The main and no-GPU
  suites skipped 60 and 77 cases respectively. Both the Vector and Media
  advisory SpotBugs tasks reported missing JSpecify classes.
- The first local Media run had no GPU device. Repeated
  `:optional:media:gpuTest --rerun` with the downloaded core and Media
  libraries, [offscreen lavapipe](#media-gpu-parity-on-linux) and the
  required GPU flag. All 19 tests passed. The three
  `:optional:html:testNativesJar --rerun` cases passed using the
  downloaded HTML classifier.
- Parsed the three workflow matrices and compared the expanded commands
  and artifact inputs. Ran `:build-logic:test --rerun
  :native:libgoldberry:checkPinnedRefs checkMarkdown`. All 459 tests
  passed, including the cache and macOS handoff checks.

### Snapshot and Qodana on 930b5bcb

The [Snapshot run](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800)
had two failed jobs. The [Linux Java check](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151898707304)
reported the performance plan's trailing whitespace and extra final
newlines. Markdown backslash breaks retain the intended line breaks.
The [Windows build](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151898706901)
failed all four `InstallerFormatTest` target cases. Gradle expanded
`RUNNER~1` to `runneradmin` in the same temporary directory. The test
uses a directory alias and checks that Gradle selected the expected
`build/staged` directory with `Files.isSameFile`.

The [Qodana run](https://github.com/DigitalSmile/goldberry/actions/runs/49358474876)
reported three new high-severity findings in its SARIF artifact. Use a
primitive signing flag in `InstallerFormat` and close both the existing
and newly opened progress steps with try-with-resources in
`NativeBuildReport.onFinish`. Keep the profile, baseline and gate unchanged.

Local verification used Linux x64, JDK 25 and Gradle 9.9.3 with a private
dependency cache. Applied the fixes to a separate checkout of `930b5bcb`.

- Ran `./gradlew --offline build checkLicenses checkMarkdown
  -Pgoldberry.skipNative=true --no-daemon --continue`. All 283 tasks
  succeeded. The licence check covered 29 components. All four staging
  cases passed. A separate Gradle `ProjectBuilder` probe reproduced the
  old path mismatch using a `.` segment. The new comparison accepted
  the alias and rejected a different directory.
- The second Java pass, `test testCodeCoverageReport
  -Pgoldberry.skipNative=true -Pgoldberry.nativeImage=true
  -Pgoldberry.coverage.both=true`, passed and reported both reflective
  and woven coverage for 15 modules. Native-dependent checks remain
  in the platform lanes.
- In the working tree, ran `checkMarkdown`, `:native:gradle-plugin:validatePlugins`,
  `:native:gradle-plugin:test` with the installer format, native distribution,
  progress and replay filters, and `:build-logic:test --rerun`. All 22
  focused cases and 457 build-logic cases passed. Compared the formatted
  performance plan and the pending Kotlin plan with their originals
  using the CommonMark renderer and observed identical HTML.
- Repeated the [Qodana scan](testing.md#reproduce-a-hosted-run-locally)
  with `jetbrains/qodana-jvm-community:2026.3` and
  `--baseline tooling/config/qodana/baseline.sarif.json`. Even with
  `--air-gapped`, the scanner needed access to the version endpoint at
  startup. Both reports used build `263.8789`, the same 86 modules and
  the same 77 source roots. The local scan passed with zero new high
  or critical findings. All 102 new moderate findings remain advisory.

The public annotations for [macOS](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151898706351),
[Media](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151898707325)
and [Vector](https://github.com/DigitalSmile/goldberry/actions/runs/49358474800/job/151898707111)
reported that GitHub could not assign a hosted runner. Check those jobs,
Windows short-name handling and the downstream publication jobs on the
next Snapshot run.

### Snapshot Media clock

The [macOS AArch64 Media job](https://github.com/DigitalSmile/goldberry/actions/runs/49156093116/job/151216699112)
was the only failed job in Snapshot on `c6433d93`. Its annotation reported
239 position reads against a minimum of 1,001. No backward jump was reported.
The test now checks all 1,500 advances of 64 samples at 48 kHz and the
two-second end position. A separate test starts a read during a refill,
after the queue grows and before the writer publishes its new end sample.
[Testing clock behavior](../book/src/adr/0560-no-test-compares-a-duration-with-a-bound-and-no-module-has-a-coverage-floor.md)

On Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3, ran
`:optional:media:test --tests '*MediaPlayerTest.positionNeverGoesBack'
--tests '*MediaPlayerTest.positionDuringRefill' :optional:media:spotlessCheck`
with the pinned Media library. Both tests and formatting passed. Both
checks also passed on one CPU with `taskset -c 0` and
`-XX:ActiveProcessorCount=1`. Removing the write lock in a temporary
copy of `Playback` made the refill check fail at 14,666,667 ns instead of
100,000,000 ns.

The full Media run also caught `VideoPlaybackTest.accurateSeek` reporting
zero immediately after a paused seek to 500 ms. A worker could clear the
new target while the request was being published. Workers now check the
request and their serial under the same lock that publishes the target.
`SeekTargetTest.staleVideoKeepsTheTarget` reproduced the reset with a
late picture notification before the fix and passed afterwards.

Ran `./gradlew --offline -Pgoldberry.skipNative=true :optional:media:check
-Pgoldberry.media.required=true -Pgoldberry.media.libdir=<media-directory>
-Pgoldberry.platform.required=true` with the local renderer and
[offscreen lavapipe](#media-gpu-parity-on-linux). Passed 2,114 main tests
(81 skipped), 1,348 without GPU (98 skipped), two classifier tests and
all 19 GPU cases. Hosted macOS verification remains open.

### December 13 CI and release rehearsal

Reviewed the failed jobs and public check annotations for `1b645898`
on 2026-12-13. The release was a manual rehearsal. No tag, remote
publication or version bump was involved.

- [Snapshot on Windows](https://github.com/DigitalSmile/goldberry/actions/runs/49146066359/job/151181905750)
  and [Release on Windows](https://github.com/DigitalSmile/goldberry/actions/runs/49148124922/job/151188502352)
  both failed during JUnit teardown of the offline archive test. The
  TestKit daemon still held its home open. The fixture now puts only
  the archive cache inside the temporary project. It still checks a
  miss followed by verified offline reuse with the task outputs removed.
- The [x64](https://github.com/DigitalSmile/goldberry/actions/runs/49148124922/job/151188502227)
  and [AArch64](https://github.com/DigitalSmile/goldberry/actions/runs/49148124922/job/151188502096)
  Linux release probes could not resolve `shm_open` and `shm_unlink`.
  Both layout jobs subsequently lacked their native artifacts. The probe,
  ZIP manifest and host linker now include `rt` on Linux. Compiled the
  pinned AsmJit `virt_mem.cpp`, `string.cpp` and `os_utils.cpp` in
  `quay.io/pypa/manylinux_2_28_x86_64` with GCC 14.2. Linking the objects
  with `-lm -lpthread -ldl` reproduced both errors. Adding `-lrt` linked
  and ran, and `readelf -d` confirmed `librt.so.1`. The host Release
  build passed `cmake --build <build> --target goldberry_static_probe
  goldberry-webview_static_probe`.
- Repeated the complete x64 core build in the same manylinux image with
  the workflow's desktop dependencies, cached pinned sources and the
  pinned PipeWire download. Configured Ninja with
  `-DCMAKE_BUILD_TYPE=Release -DGOLDBERRY_STATIC_ARCHIVES=ON
  -DGOLDBERRY_TARGET_ID=linux-x64`. Both `cmake --build <build> --target
  install` and the standalone `goldberry_static_probe` passed. The probe
  linked `librt.so.1`. The highest GLIBC symbol version in the installed
  shared library was 2.27.
- The [Nightly benchmark](https://github.com/DigitalSmile/goldberry/actions/runs/49146905520/job/151184647839)
  let the models behind its observables be collected. An isolated
  Temurin 25.0.5.1 run with `-Xms32m -Xmx32m -XX:+UseSerialGC` reproduced
  the failed read. With the owners retained, all three affected methods
  and the value checks outside their timed loops passed. All nine cases
  in `:example:benchmark --tests '*BindingBenchmark*' --rerun` passed.

Local verification used Linux x64, JDK 25 and Gradle 9.9.3 with
`--offline -Pgoldberry.skipNative=true`.

- Ran the [release rehearsal](releasing.md#rehearsing-locally) with
  `publishToMavenLocal -Dmaven.repo.local=<temporary-directory>`,
  `:native:gradle-plugin:nativeReleaseArchives`, `checkLicenses
  -Pgoldberry.releaseCheck=true` and `:native:libgoldberry:checkPinnedRefs`.
  The Linux x64 inputs were local builds. Other targets included
  fixtures. All seven ZIPs passed `sha256sum --check --strict SHA256SUMS`.
  The staged plugin contained the same manifest, and both Linux static
  ZIPs listed `rt`. All 29 licence disclosures passed.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc` with the five artifact directories,
  `goldberry.consumer.repository` and `goldberry.consumer.portableRepository`
  set to that repository, plus `-Pgoldberry.consumer.offline=true` and
  a read-only dependency cache. All 130 enabled tests passed, including
  the offline cache test, both markers, the release archives and all
  three portable distribution tests. The embedded native rebuild test
  remained skipped. The release job's 20 SVG tests and all 457 included
  build tests passed.
- The first complete local build found two `BoundaryTest` violations
  in the new static lookup. Moved the lookup, path handling and tests
  from Common to `dev.goldberry.natives.packaging` with qualified access
  for Media, Vector and HTML. Kept the architecture rules unchanged.
  The running build still had the previous native JAR for optional module
  Javadoc. Its GPU suite had no display and the local Media and Vector
  installs predated the pinned builds. Rebuilt the JARs, supplied the
  current library directories and used offscreen SDL with lavapipe.
  All seven boundary checks passed. The static counter built with the new
  module layout and passed its smoke check again after relocation.
- Use `cmake --build build/litehtml-probe` to refresh the test-only
  `libgoldberry_litehtml_probe.so`. Passing the production adapter to
  `-Dgoldberry.litehtml.probe.library` left the experimental entry points
  missing. Run the module-path launch and build sequentially. Overlapping
  Gradle invocations in the same checkout temporarily removed the widget
  classes during downstream test compilation. The separate module-path
  launch painted three Showcase frames. The sequential build passed the
  affected compilers, all 495 HTML tests and all 317 enabled Vector tests.
- With default lavapipe filtering, ten Media GPU cases reproduced the
  [known three-level channel difference](#media-gpu-parity-on-linux).
  All 19 passed with the reference sampler. No shader or comparison
  tolerance changed. Repeated `build checkLicenses :build-logic:test
  publishToMavenLocal :native:gradle-plugin:nativeReleaseArchives` with
  the rehearsal inputs, `-Dgoldberry.gpu.videoDriver=offscreen` and the
  current platform, Media, Vector, HTML and probe libraries. The build
  and local publication passed. Markdown verification runs separately
  on the proposed commit tree.

Hosted Windows, Linux AArch64 and the complete GitHub Actions chain
need another run on the corrected revision.

### Static analysis

- `BoundaryTest` and `DeterminismTest` exercise package boundaries and the
  deterministic layer. `PackageInfoTest` checks package documentation and
  nullness marking.
- The Java conventions wire Spotless and PMD into `check`. Error Prone and
  NullAway run during compilation where enabled. NullAway checks packages
  marked by JSpecify in those modules. SpotBugs produces advisory HTML reports
  in `build/reports/spotbugs/`.
- Published Java modules run Javadoc with doclint during `check`.
  `checkMarkdown` checks trailing whitespace and final newlines, and
  `formatMarkdown` fixes them.
- Run `python3 tooling/tools/book/guide_links.py` to check Java guide links and
  source-doc conventions locally. `SourceDocsTest` applies the repository rules
  during the included-build tests.
- [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml)
  run in separate Actions workflows. See the [Qodana runbook](testing.md#qodana--intellijs-inspection-set)
  for its local scan and gate.

The job reports findings at all severities. Its gate allows zero **new
Critical and High** findings and has no threshold for the overall count.
The [committed SARIF baseline](../tooling/config/qodana/baseline.sarif.json)
contains 250 records, of which 248 are `unused` and two are
`WhileCanBeDoWhile`. Qodana marks fingerprints that match as `unchanged`.
Moved or refactored code can produce a new fingerprint for an existing
issue. [Baseline matching](https://www.jetbrains.com/help/qodana/baseline.html) ·
[Quality gates](https://www.jetbrains.com/help/qodana/quality-gate.html)

CodeQL results belong to a specific branch, commit and analysis category.
Compare the same filters and tracked files when reconciling local SARIF with
GitHub alerts. Confirm the CodeQL job completed and Qodana's inspection ran
and passed the gate on the revision under review.
[CodeQL reproduction](testing.md#codeql-and-github-code-scanning) ·
[Qodana reproduction](testing.md#reproduce-a-hosted-run-locally)

### Release checks

Run the repository, guide and site checks before a numbered release. Use
JDK 25 for doclint and a native renderer for the full Showcase suite.
The repository suite includes `SourceDocsTest`, `BookTest` and
`DecisionLogTest`. Showcase runs `BookMarkupTest` against the real catalogue.

```sh
./gradlew :build-logic:test checkMarkdown javadoc
./gradlew :example:test
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
MDBOOK_OUTPUT__HTML__SITE_URL=/docs/ mdbook build book -d /tmp/goldberry-site/docs
./gradlew checkLicenses -Pgoldberry.releaseCheck=true
```

- Dispatch **Release → Run workflow** on the candidate master commit. Inspect
  the `goldberry-maven` rehearsal artifact. Check all four targets, Linux x64 and
  AArch64, macOS AArch64 and Windows x64, for the desktop, Media and Vector
  classifier jars and layout stamps. Check the web-view shim and optional
  HTML classifiers where published. Check the marker, implementation and
  consumer results in the rehearsal job. Cover the same artifact matrix in
  the native lanes before publication. [Release workflow](../.github/workflows/release.yml) ·
  [Local packaging rehearsal](releasing.md#rehearsing-locally)
- Review the upstream notices against the current pins. Refresh a component's
  licence from the pinned checkout after an update. Check that the README,
  installation guide, first application guide, site preview announcement and
  changelog use the correct version and coordinates.
  `ReleaseNotesRepositoryTest` checks the coordinates against the changelog.
  Review the generated notes with `./gradlew -q :core:releaseNotes`.
- Check the promoted examples and screenshots, Showcase guide links, card
  coverage and the shipped search index. After adding or renaming a Showcase
  card, regenerate the index with
  `./gradlew :example:test --tests '*SearchIndexTest*' -Dgoldberry.golden.update=true`.
  [Guide and picture commands](book.md#pictures)
- After changing the Gradle wrapper, check `./gradlew --version` with a fresh
  Gradle user home on JDK 25. Use the published binary distribution SHA-256
  when regenerating it and compare the wrapper JAR with the checksum for the
  same release. [Gradle release checksums](https://gradle.org/release-checksums/)

### Book and site checks

```sh
./gradlew :build-logic:test checkMarkdown
./gradlew :example:test --tests '*BookMarkupTest*' -Pgoldberry.skipNative=true
./gradlew -p tooling/build-logic test --tests 'dev.goldberry.build.site.*'
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
python3 tooling/tools/book/guide_links.py
```

The included build covers links, anchors, catalogue headings and source
documentation. Pages checks the assembled artifact, including paths in
`site/content.js` and `site/news.js`. Match download metadata to the published
filenames. Run the picture tests without the update flag to verify a visual
change. After deployment, check the landing page, `/docs/`, `/sitemap.xml`,
`/robots.txt` and `/llms.txt`. The Node suite covers consent and the book's
screenshot viewer.
[Book runbook](book.md) · [Site deployment](site.md)

### Compare Showcase resize traces

Run the Text screen on the same display with the same refresh rate, scale,
renderer and window sizes. For example, on a GNOME Wayland session, run this
command once with `driver=x11` and again with `driver=wayland`.

```sh
driver=x11
./gradlew :example:run -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/path/to/libgoldberry.so \
    -Pgoldberry.example.screen=text -Pgoldberry.example.frames=300 \
    -Pgoldberry.example.size=960x640 -Pgoldberry.example.resize=1280x800 \
    -Dgoldberry.log.level=TRACE -Dgoldberry.backend.videoDriver="$driver" \
    > "$driver.log" 2>&1
```

Check that both runs reach the frame limit and report the intended display
refresh and GPU backend. The comparison reports median frame, paint and
present times for the acknowledged size transitions common to both traces.
[Resize target](#desktop-frame-pacing)

```sh
python3 tooling/tools/render/compare_resize.py x11.log wayland.log
```

The frame limit checks completion. Compare the cadence against the
16.7 ms frame budget at 60 Hz and inspect late frames as well as median
timings. Run the comparator tests with
`python3 -B -m unittest discover -s tooling/tools/render -v`.

### Media GPU parity on Linux

Run the parity suite headlessly with the installed renderer and Media
library. Use task-scoped `--rerun` when changing the driver environment so
the comparison executes on the selected Vulkan implementation.

```sh
VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json \
GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true \
./gradlew :optional:media:gpuTest --rerun -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/path/to/libgoldberry.so \
    -Pgoldberry.media.libdir=/path/to/media/lib \
    -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true
```

This selects lavapipe's reference filtering path. Run again with
`GALLIVM_PERF` unset to measure the default sampler. On Mesa 26.0.8 the
default 8-bit filter produced a three-level red, green or blue channel
delta in some fixtures, and the reference path met the two-level bound.

For a shader change that addresses the default filter, rerun against default
lavapipe sampling and measure its cost on a hardware driver.

## Feature acceptance

### Optional content module acceptance

| Work | Check |
|---|---|
| Interactive diagram | Pan and zoom the Showcase approval flow. Click a node and reach it by keyboard. Both report the same ID. Update the workflow while zoomed in and confirm that selection, the updated label and the rejection loop still identify the right step. |
| Spreadsheet grid | In the configuration matrix, reject a paste across a read-only column and round-trip a range with empty cells through TSV. Instrument cell requests on a large synthetic sheet and confirm that scrolling requests a bounded window on both axes. |
| Maps | Pan and zoom an offline route map. A marker stays aligned with its route, selection reports its ID and a missing tile leaves adjacent tiles usable. |
| EPUB | Open an offline manual, follow a cross-chapter link with a relative image, resize and reopen at the saved passage. |
| 3D models | Open a two-part GLB, fit both parts in view, orbit and select the rear part by its ID. Check the message for unsupported required asset features. |
| Diff viewer | Use one pair of files with an insertion, a deletion and a wrapped replacement. Check that unified and side-by-side modes visit the same changes in order. |

For each new view, cover model changes and keyboard behavior. Exercise KDL
discovery in a consuming application on the module path. For a module with
a native dependency, exercise classifier packaging and a Native Image
launch before publication. [Content module plan](content-modules-plan.md)

### Widget acceptance

| Widget | Check |
|---|---|
| Number field | With a step of 0.25, type `-`, finish typing `-1.25` and commit. The model receives one valid number. Stepping up yields `-1.00`. Test both bounds, an invalid commit and cancellation. |
| Command palette | Open it by keyboard, narrow the list, move to a result and press Enter. Exactly one command runs. Escape dismisses the palette and returns focus to the invoker. Removing a recent entry clears it from the results. |
| Property grid | Change an approval step's label and timeout, reject an invalid timeout and reset the original value. Switch steps with a draft open and check that the next step shows its own values. |
| Split button | Choose “Run native” from the menu and repeat it with the primary button. Opening or dismissing the menu leaves the run count unchanged. |
| Range slider | Trim a clip with the pointer. Bring both endpoints together and separate them again using the keyboard. Check the reported endpoints after each change. |
| Tree table | Expand a Gradle module to compare task durations. Collapse it while a child is focused and confirm that focus returns to the parent. |
| Filter builder | Build “Status is Open AND (Priority is High OR Owner is me)”, save and reopen it, then edit one rule. Confirm that grouping and value types survive the round trip. |
| Dock layout | Move an inspector beside an editor, restart and restore the arrangement. Remove a panel and repeat to check that the remaining panels are reachable. |

Use offscreen interaction tests for keyboard operation, validation, model
updates and focus restoration. Check light and dark rendering for states
that change appearance. [Widget expansion plan](widget-expansion-plan.md)

### PDF engine acceptance

- **Module boundary.** Use `jdeps --print-module-deps` on a minimal modular
  consumer, run it in a `jlink` image without `java.desktop` and inspect the
  distribution for PDFium binaries.
- **First thumbnail.** Use a self-authored one-page PDF with a coloured path
  and asymmetric Flate image to probe the exported paint operations, clipping
  and pixel ownership. Read the page box in a renderer-free test. In a
  renderer-backed test, check all four corners after cropping, rotation and
  rendering at two sizes. Opening an encrypted file must give a typed result.
- **Representative attachments.** Use the report with subset fonts and
  Cyrillic, a scanned page, and a slide with a reused Form XObject. Check that
  a rotated phrase can be selected at two zooms and copied verbatim, a JPEG
  scan paints and a link lands on the correct page after an incremental update.
- **Viewer.** Switch files during rendering and check that only the new
  document appears. Revisit an evicted page. Use a driven event loop for
  zoom, selection, cancellation and close.
- **Packaging.** Check KDL discovery in a consuming application on the
  module path. On each supported desktop, run a GraalVM Native Image smoke
  test that opens a fixture, renders a thumbnail and extracts a phrase.
  Compare the packaged bytes of a base app with the same app plus PDF.
- **Fixtures and benchmarks.** Use deterministic samples with documented
  redistribution rights. Assert object resolution, glyph placement,
  extracted text and error results in Java-only tests. Cover truncated
  streams, invalid offsets, cycles, budget exhaustion and an unsupported page
  beside a supported one. Use pixel goldens with known expected output and
  benchmark first-thumbnail latency, repeated zoom, peak memory and raster
  cache bytes on the same fixtures. Record which fixture demonstrates each
  supported-feature matrix row. [PDF engine plan](pdf-engine-plan.md)

### Guest engine releases

2026-12-17, Linux x64 working tree based on `752e9f8c`. Temurin
25.0.5.1+2, Gradle 9.9.3, Reims 11.1.90, worker ABI 1.
[Decision](snapshot/adr/0819-guest-engines-have-independent-release-tags.md) ·
[Runbook](releasing.md#guest-engine-releases)

- Ran `python3 -B native/guest-engine/prepare.py "$reims"` and the
  corresponding `--check` with the pinned upstreams. Two source bundles
  from an isolated Git fixture and those checkouts compared byte for byte.
  Verified 12,023 tracked source files across Reims, dtc and keycodemapdb.
- Ran `python3 -B -m unittest discover -s native/guest-engine -q` and
  repeated with `-s native/guest-engine/probe/macos`. Passed 32 and 43 tests.
  Fixtures covered a malformed tag, stale sources, a bad checksum, mixed
  platform metadata and the complete three-host manifest and pins.
  GNU tar and bsdtar both passed the packaging fixtures. Ran
  `actionlint .github/workflows/*.yml` with 1.7.12 and `bash -n` on each
  build, release and probe script.
- Reused the [packaged Linux worker](#linux-guest-application-job) for the
  [archive rehearsal](../native/guest-engine/README.md#verify-a-release-archive).
  Ran `goldberryResolveGuestEngine --offline --configuration-cache` twice
  in a standalone consumer with a private Gradle user home and the local
  archive and digest. Verified reuse. Ran `probe/verify.sh "$cachedApp" tcg`
  against the cached installation. Both test guests passed boot, echo,
  shutdown, restart and concurrent worker checks. With no properties the
  development plugin rejected the missing remote pin. In a disposable
  copy of the plugin JAR the matching Linux digest enabled offline reuse.
- A resource ownership check caught the missing declaration for
  `guest-engine.properties`. Added the resource glob and reran
  `./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true
  :native:gradle-plugin:jar :native:gradle-plugin:test --rerun
  :native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc :build-logic:test --rerun
  :native:libgoldberry:checkPinnedRefs :example:run -Pgoldberry.example.frames=3
  -Dgoldberry.backend.videoDriver=dummy -Dgoldberry.native.library=<linux-x64-library>`.
  Passed 497 build-logic tests and 242 plugin tests. The same 17 optional
  plugin checks as the Linux application job skipped. The module-path
  launch painted three CPU frames. `./gradlew --offline --max-workers=2
  -Pgoldberry.skipNative=true checkLicenses checkMarkdown` and
  `git diff --check` passed.

**Open.** The hosted matrix, Mac signing and notarization, clean-host
dependencies, distribution source and notice review, first tagged draft,
public release and downloads using published pins remain unverified.
The Linux rehearsal reused built libraries. No hosted workflow ran.

### Linux guest accelerators

2026-12-19, working tree including `30d2dcda` and the ARM64 recipe.
Linux x64, Intel Core i7-4790K, 31,013 MiB RAM, Ubuntu 26.04.1,
Temurin 25.0.5.1, Gradle 9.9.3 and Reims 11.1.90.
[Decision](snapshot/adr/0826-linux-guest-builds-select-one-accelerator.md) ·
[Managed counter](../native/guest-engine/probe/README.md#run-the-managed-counter) ·
[Progress](gradle-plugin-progress.md#managed-guest-builds)

- **Plugin.** Used an isolated Gradle home and ran `./gradlew --offline
  -Pgoldberry.skipNative=true :native:gradle-plugin:test --rerun
  :native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc :native:gradle-plugin:jar checkLicenses
  checkMarkdown --continue`. Passed 286 tests. The 17 optional skips
  cover published consumers and artifacts, release archives, MSI and
  DMG. TestKit checked TCG policy on both targets, KVM selection under
  `DENY`, rejection on ARM64 and a failed KVM worker exit. Repeated
  the [offline Qodana scan](#qodana-161) with `--only-directory
  native/gradle-plugin` including the working tree changes. It passed
  with 19 weak warnings for unused declarations. Ran
  `:build-logic:test --rerun checkMarkdown checkLicenses` with the
  same offline settings. All 497 build-logic tests passed.
- **Worker.** Ran `JOBS=4 native/guest-engine/build.sh "$reims" "$build"`
  on the prepared source tree. The host lacked Python packaging tools
  and Nettle headers. Extracted Ubuntu packages into the build directory
  and relinked without that private search path. Checked the three
  exports, dependencies and absence of RPATH and RUNPATH. Target
  headers enabled TCG on both and KVM only on x86. Ran
  `python3 -B -m unittest discover -s native/guest-engine -q` and repeated
  for `native/guest-engine/probe/macos`. All 39 and 43 tests passed.
  Ran `probe/run.sh`, `probe/package.sh` and `release/package.sh`.
  The extracted archive passed both TCG boots, echo, shutdown, restart
  and concurrent worker checks.
- **TCG.** See the [Linux x64 fixture](#linux-x64-guest-elf-inspection)
  and [ARM64 fixture](#linux-arm64-guest-builds) for build, test,
  disk reuse and relocation results. Packaged `pc-tcg` and `arm-tcg`
  sessions received `CANCEL` after `READY`, reported `FAILURE CANCELLED`
  and exited 1. Fresh sessions reached `READY` and stopped with exit 0.
  The new worker also passed `probe/linux/check-result.sh` under TCG
  with the KVM-built x64 counter and the previous ARM64 counter.
- **TCG, application recovery.** On both Ubuntu disks the initial
  application jobs reached a local harness limit during host CPU
  contention. SIGTERM cancelled the ARM64 coordinator during boot
  and the x64 coordinator during transfer. Neither published a result.
  Fresh `linux-arm64-cloud-build` and `linux-cloud-build` jobs on
  those disks reached the Wrapper. Each compiled and ran a C program
  and returned a matching receipt, report and target ELF. Both disk
  chains passed `sha256sum -c SHA256SUMS`. Under load, ARM64 device
  discovery took almost ten minutes and the guest logged journal
  flush and Netplan failures. Neither prevented the offline build.
- **KVM, Linux x64 guest.** Created a fresh cache with the pinned
  Ubuntu Minimal image and the x64 tool archive from the ARM64
  regression run. Both workers' agent JARs had the same SHA-256.
  Used the [managed fixture](../native/guest-engine/probe/README.md#run-the-managed-counter)
  with the default emulation policy `DENY`. Ran `./gradlew --offline
  --configuration-cache :app:goldberryDoctor --targets=linux-x64
  :app:goldberryBuildLinuxX64 -Pgoldberry.linux.accelerator=kvm`
  with the local worker archive, digest, cache and tools. The doctor
  reported access to `/dev/kvm`. The installer and build selected
  `-accel kvm -cpu host`. Both kernels identified KVM. The guest
  used two virtual CPUs and 8 GiB for the build. GCC 15.2.0 built
  both libraries and GraalVM Community 25.4.4.1.1 built the counter.
  All 13 tasks passed. The JVM and Native Image tests returned 41
  and the packaged counter returned 1. The guest took 2m 2s.
  The host invocation including provisioning took 5m 31s under load.
- **KVM, collection and recovery.** Verified both receipts, workspace
  removal, all three hashes in `linux-elf.txt` and the `$ORIGIN` RUNPATH
  with `readelf -d`. Ran `probe/linux/check-result.sh "$app" "$smoke"
  --kvm` on a moved copy in a compiler-free guest. The descriptor and
  support library failure and recovery cases passed. Repeated the
  hardware check with `/dev/kvm` unavailable. QEMU reported a KVM
  initialization error and exited without a TCG boot. On another
  `linux-kvm-cloud-build`, sent SIGTERM after the worker reported
  Wrapper execution. The coordinator exited 143, the child exited
  and neither `incoming` nor `result` remained. A new job on the same
  disk compiled and ran a C program with the Wrapper. Verified the
  x64 ELF header, job receipt, test output and `sha256sum -c SHA256SUMS`.
- **Open.** Repeat on ARM64 hardware with the host-specific accelerator.
  Neither the emulated ARM64 run nor Linux x64 KVM qualifies that path.

### Linux ARM64 guest builds

2026-12-19, Linux x64 working tree based on `64e92b69`, Ubuntu 26.04.1,
Temurin 25.0.5.1, Gradle 9.9.3 and the packaged Reims 11.1.90 worker.
[Decision](snapshot/adr/0825-linux-arm64-boots-a-pinned-kernel-and-uses-target-tools.md) ·
[Recipe](../native/guest-engine/probe/README.md#build-the-counter-for-linux-arm64) ·
[Progress](gradle-plugin-progress.md#managed-guest-builds)

- Verified the Ubuntu Minimal ARM64 base and kernel from the 20261215
  release and the GraalVM Community 25.4.4.1.1 archive against their
  SHA-256 pins. Verified the Ubuntu release signature with `gpgv` and
  the ARM64 package index digest. Staged 15 packages from that index.
  Ran `probe/linux/arm64-tools.sh "$agent" "$cache" --offline` with
  the ARM64 JDK. Repeated assembly produced an identical tar and the
  extracted kernel matched the Ubuntu disk. A separate user-mode
  rehearsal ran the target compiler, assembler, linker, zlib program,
  Java and Native Image version checks.
- Ran `probe/package.sh`, `release/package.sh` and
  `probe/run.sh "$libs" "$libs" "$libs/virt.bin"` using the existing
  shared libraries. Both architectures passed boot, serial echo,
  concurrent workers, cancellation and shutdown. Agent tests rejected
  mismatched targets and older ARM64 protocol greetings. Ran
  `python3 -B -m unittest discover -s native/guest-engine -q` and repeated
  for `native/guest-engine/probe/macos`. All 37 and 43 tests passed.
  The updated `probe/linux/check-result.sh` passed with the previous
  x64 counter in a clean VM.
- An initial firmware boot stalled with the maximum CPU model. Cortex-A72
  with GICv3 reached Ubuntu, but device discovery exceeded the guest's
  90-second deadline. Direct kernel boot with a longer device timeout
  mounted both boot partitions. Early cloud-init tried to grow the root
  partition via an unresolved device path. Moved the resize after device
  discovery. Stopped the two superseded installers. Neither published
  a ready image.
- Ran `GoldberryProbe linux-arm64-prepare "$cache" "$tools"` offline.
  Cloud-init completed but the first readiness check failed. The worker
  discarded the disk. Booted a minimal ARM64 kernel and BusyBox with
  `linux-arm64-engine` and checked the six readiness bytes directly on
  `/dev/vport0p1`. Switched the agent and installer to that character
  device after checking the expected port name in sysfs. Repackaged the
  worker and repeated preparation. Ubuntu 26.04.1 grew the filesystem,
  reported glibc 2.43 and Native Image 25.0.4.1.1, compiled and ran the
  zlib check, sent readiness and powered down. The recipe, kernel, base
  and disk passed `sha256sum -c SHA256SUMS`.
- Used an isolated Gradle home with the shared dependency cache read-only
  and `./gradlew --offline --no-daemon --max-workers=2 -Pgoldberry.skipNative=true`.
  Ran `:native:gradle-plugin:jar :native:weaver:jar :core:jar
  :tooling:bom:generatePomFileForMavenPublication :native:gradle-plugin:validatePlugins`.
  In the generated managed fixture, ran
  `:app:goldberryDoctor --targets=linux-arm64` and a dry run of
  `:app:goldberryBuildLinuxArm64` with the configuration cache. Only the
  requested ARM64 tasks appeared. The doctor left the producer pending.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
  :build-logic:test --rerun checkLicenses checkMarkdown :example:run
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
  -Dgoldberry.native.library=<local-linux-x64-library> --continue`.
  The XML results counted 285 plugin and 497 build-logic tests passed.
  The 17 skips cover published consumers and artifacts, release archives,
  MSI and DMG. The Showcase painted three CPU frames. TestKit checked
  the separate ARM64 cache, workspace, receipt and configuration reuse.
  Keeping the existing x64 preparation task type exposed an up-to-date
  skip because Gradle did not inherit `@UntrackedTask`. Restored it
  on that type and reran the full plugin tests, checks, validation and
  Javadoc with the same passing counts.
- Repeated `:app:goldberryBuildLinuxX64 --offline --configuration-cache`
  with the new worker, a fresh disk and the prior classifier fixture
  and x64 executable. Both callback tests returned 41. The counter
  returned 1. The receipt, moved counter in a clean VM and disk
  checksums passed.
- Compiled the fixture's `counter.c` and `support.c` with ARM64 cc1,
  assembler and linker under `qemu-aarch64`. Ran `NativeCounter --test`
  with the ARM64 GraalVM JVM under the same user-mode emulator. It
  returned 41. Separately, ran `:app:goldberryBuildLinuxArm64 --offline
  --configuration-cache` on the prepared disk. The host reused the
  image. The ARM64 agent accepted the project, ran the offline Wrapper
  and built both libraries. The JVM callback test returned 41.
  GraalVM detected AArch64 GCC 15.2.0 and registered one FFM downcall
  and one upcall. It built a 13,175,016-byte executable. The native
  callback test returned 41 and the packaged application returned 1.
  All 13 guest tasks passed. Only the prepare and build tasks ran on
  the host. Checked both receipts, workspace cleanup, absence of host
  C outputs and the three SHA-256 digests against `linux-elf.txt`.
  `file` identified an AArch64 PIE with `/lib/ld-linux-aarch64.so.1`.
  `readelf -d` confirmed the support library and `$ORIGIN` RUNPATH.
- Used the pinned kernel, Ubuntu ARM64 BusyBox static 1.37.0-7ubuntu1
  and the loader, libc and zlib from the same Minimal base. Ran
  `probe/linux/check-result.sh` on a copy of the returned distribution.
  The counter ran in a separate ARM64 VM without GraalVM or GCC.
  Removing and restoring the descriptor and supporting library produced
  the expected failures and recoveries. Rechecked the read-only image
  chain and repeated the relocation check for both architectures.
- The host reported 1 hour 4 minutes for the emulated build. The
  guest reported an invalid duration because the RTC driver reset the
  wall clock after Gradle started. Loaded `rtc-pl031` via the kernel
  command line during early boot. On the next boot of the same disk,
  the console confirmed clock initialization before the agent started.
  Reused the compiled counter in a second copy of the fixture and
  rebuilt both libraries. The 13 guest tasks took 4 minutes 11 seconds
  and the host invocation completed in 7 minutes 26 seconds. Both
  callback checks and the packaged smoke check passed again.

**Open.** Hardware acceleration, other hosts and automatic cross-platform
dependency staging need separate verification.

### Linux x64 guest ELF inspection

2026-12-19, Linux x64 working tree based on `f0b452f7`, Ubuntu 26.04.1,
Temurin 25.0.5.1, Gradle 9.9.3 and the packaged Reims worker under TCG.
[Decision](snapshot/adr/0824-linux-guest-builds-check-the-staged-and-returned-elf-files.md) ·
[Guide](snapshot/goldberry-gradle-plugin.md#check-linux-library-dependencies) ·
[Progress](gradle-plugin-progress.md#managed-guest-builds)

- Used a private Gradle home, the shared dependency cache read-only
  and `./gradlew --offline --no-daemon --max-workers=2 -Pgoldberry.skipNative=true`.
  Ran `:native:weaver:jar :core:jar :tooling:bom:generatePomFileForMavenPublication`
  and `:native:gradle-plugin:jar :native:gradle-plugin:validatePlugins`.
  The first focused tests exposed acceptance of a missing directory
  before `..`, disabled default lookup, a checksum mistaken for a library
  and a missing second producer output hidden by an up-to-date check.
  After correction, all 22 tests in `ElfFileTest`, `LinuxRuntimeTest`,
  `NativeInputsTest`, `LinuxGuestBuildTest` and `StageNativeLibrariesTest`
  passed. TestKit reused the configuration cache and preserved the last
  valid library directory across a failed inspection.
- Ran `:app:goldberryBuildLinuxX64 --offline --configuration-cache` with
  the [managed counter](../native/guest-engine/probe/README.md#run-the-managed-counter)
  and the prepared Ubuntu image. Reused the prior Native Image executable
  and the offline classifier for `libsupport.so`. The guest built
  `libcounter.so` with GCC, staged both sources and ran all 13 tasks.
  The JVM and native callback checks returned 41. The packaged counter
  returned 1. Verified the receipt, workspace cleanup and absence of host C
  outputs. Compared `linux-elf.txt` with `readelf -dV` and `sha256sum`.
  The executable needs libc and zlib. The library needs `libsupport.so`
  through `$ORIGIN`. The image passed `sha256sum -c SHA256SUMS`.
- Copied the distribution and ran `native/guest-engine/probe/linux/check-result.sh`
  with the packaged worker. The compiler-free VM verified a moved path
  containing a space, a separate working directory and failure and
  recovery after removing each of the descriptor and support file.
  Rechecked the files with the revised reader. A separate copy without
  the supporting library failed static inspection. Inspected the previous
  desktop executable alongside the local dynamic core and WebView libraries.
  The report distinguished optional desktop imports. Compared numeric
  version limits with `readelf -V` on the Ubuntu C and C++ runtimes.
- Ran the standalone desktop counter's `goldberryBuildLinuxX64 --offline
  --configuration-cache` on the same prepared image. Declared the two
  returned libraries as a local directory. The JVM guest executed 11 tasks,
  including staging, one passing JUnit test and the packaged smoke check.
  The receipt matched and the host removed the workspace. The report
  resolved `libsupport.so` under `goldberry-native-libraries/`. Both files
  matched the inputs byte for byte. Copied the distribution to
  `moved desktop` and ran its `bin/hello --smoke` from `/tmp` successfully.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
  :build-logic:test --rerun checkLicenses checkMarkdown :example:run
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
  -Dgoldberry.native.library=<local-linux-x64-library> --continue`.
  All 497 build-logic tests passed. The Showcase painted three CPU
  frames. The plugin suite found one worker fixture returning plain text
  as a launcher. Gave it a runnable shell script and repeated the plugin
  tests and checks. The XML results counted 283 passes and 17 skips for
  published consumers and artifacts, release archives, MSI and DMG.
  Plugin validation, Javadoc, `checkMarkdown`, `checkLicenses` and
  `git diff --check` passed.

**Open.** Other target profiles, arbitrary runtime loads, live WebView,
and clean desktop qualification remain separate checks.

### Automatic Linux x64 guest builds

2026-12-18, Linux x64 working tree based on `185fea1a`, Ubuntu 26.04,
Temurin 25.0.5.1, Gradle 9.9.3, GraalVM Community 25.4.4.1.1,
GCC 15.2.0 and the packaged Reims libraries under TCG.
[Guide](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest) ·
[Decision](snapshot/adr/0823-automatic-guest-builds-use-a-job-local-maven-repository.md) ·
[Progress](gradle-plugin-progress.md#managed-guest-builds)

- Ran `probe/package.sh`, `release/package.sh` and
  `probe/run.sh "$libs" "$bios" "$virt"` against the existing shared
  engines. Both CPU probes, process cancellation and the agent checks
  passed. The latest worker requires the `GBA/3` init script capability
  for automatic jobs. The worker rejects missing offline Ubuntu inputs
  while holding the cache lock.
- Copied the standalone desktop counter with its Gradle settings,
  project Wrapper, sources and local snapshot repository. Added
  `execution.emulation` and `smokeArgs` and configured the engine
  path, trusted checksum, Linux cache and GraalVM home. Kept the host
  composite plugin build. Used private Gradle homes and a read-only
  host dependency cache. Started with the verified Ubuntu base file
  and no tool archive or prepared disk.
- Ran `./gradlew --offline goldberryPrepareLinuxX64`. The task assembled
  the local tools and published a verified disk in five minutes.
  Ran `./gradlew --offline --configuration-cache goldberryBuildLinuxX64`.
  Gradle reused that disk and transferred 15 MiB of dependencies. The
  guest ran all ten tasks, including `test`, `installDist` and the smoke
  check. The returned XML reported one passing `HelloTest` with no skips,
  `reports/build.txt` recorded `smoke=passed` and
  `result/distribution/bin/hello --smoke` passed on the host.
  The job removed its staged workspace. `sha256sum -c SHA256SUMS`
  passed for the recipe, base and disk.
- On a separate copy of the staged inputs, ran the project's Wrapper
  with `--offline --init-script goldberry-guest.init.gradle test installDist`
  on GraalVM with an empty dependency cache. All nine tasks and the moved
  launcher smoke check passed.
- Repeated with the final `GBA/3` worker, a fresh cache and the pinned
  Ubuntu base. A native build provisioned the disk. A second project
  ran `./gradlew --offline goldberryBuildLinuxX64` on the same disk
  while the native guest was active. The JVM Wrapper completed all ten
  tasks in 4 minutes 27 seconds. Checked the job receipt, one passing
  JUnit test, `smoke=passed`, removal of the staged workspace, the
  returned launcher and all three image checksums.
- Ran the desktop counter from that fresh cache with
  `./gradlew --offline --no-daemon --max-workers=2 --configuration-cache
  goldberryBuildLinuxX64 -Pgoldberry.guestNative=true`. Provisioning,
  emulated compilation, tests and transfer completed in 1 hour 12
  minutes 58 seconds. The guest Wrapper executed all 13 tasks, including
  `nativeCompile`, `nativeDistribution`, `test` and `goldberryPackageGuest`.
  The receipt matched the job, the XML reported one passing test and
  `reports/build.txt` recorded `executable=hello` and `smoke=passed`.
  Ran the returned 52,365,568-byte executable with `--smoke` from another
  directory with only `HOME`, `PATH=/usr/bin:/bin` and `LANG=C.UTF-8`.
  It printed `Goldberry counter smoke passed`. Checked workspace cleanup,
  the absence of a host compilation and the worker and image checksums.
- Ran `./gradlew --offline --no-daemon --max-workers=2 -Pgoldberry.skipNative=true
  :native:gradle-plugin:jar :native:gradle-plugin:test --rerun
  :native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc :build-logic:test --rerun checkLicenses
  checkMarkdown :example:run -Pgoldberry.example.frames=3
  -Dgoldberry.backend.videoDriver=dummy -Dgoldberry.native.library=<local-linux-x64-library>
  --continue`. All 497 build-logic tests and 272 plugin tests passed.
  The 17 skips covered published artifacts and consumers, release archives
  and Windows and macOS installer tools. The Showcase painted three CPU
  frames. TestKit checked offline plugin resolution in a second Gradle
  home, configuration cache reuse, preparation overrides and isolation
  of project producers. Ran `python3 -B -m unittest discover -s native/guest-engine -q`
  and repeated for `native/guest-engine/probe/macos`. All 35 and 43 tests passed.

**Open.** Qualify additional hosts, third-party build plugins and
Gradle-specific variants. The toolchain recipe still uses the local
Ubuntu compiler packages.

### Managed Linux x64 application build

2026-12-18, working tree based on `185fea1a`, Linux x64, Ubuntu 26.04,
Temurin 25.0.5.1, Gradle 9.9.3, GraalVM Community 25.4.4.1.1 and
the packaged Reims 11.1.90 engines with TCG.
[Managed counter](../native/guest-engine/probe/README.md#run-the-managed-counter) ·
[Guide](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest) ·
[Decision](snapshot/adr/0822-a-managed-build-runs-one-project-task-in-a-disposable-guest.md)

- Used a private Gradle home, the shared dependency cache read-only and
  `./gradlew --offline --no-daemon --max-workers=2 -Pgoldberry.skipNative=true`.
  Ran `:native:weaver:jar :core:jar :tooling:bom:generatePomFileForMavenPublication`
  and `:native:gradle-plugin:jar :native:gradle-plugin:test --rerun
  :native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc --continue`. 262 tests passed. The 17
  skips covered published consumers and artifacts, release archives and
  Windows and macOS installer tools. TestKit used a local worker double,
  changed the selected input between configuration cache hits and
  checked redaction, independent receipts and output directory exclusions.
- Ran `probe/run.sh "$libs" "$bios" "$virt"`, `probe/package.sh` and
  `release/package.sh` against the existing shared engines. Worker boot,
  concurrent sessions and cancellation passed for both CPU architectures.
  Process tests covered supervisor shutdown during boot, execution and
  after receipt. Ran `python3 -B -m unittest discover -s native/guest-engine -q`
  and repeated with `native/guest-engine/probe/macos`. All 35 and 43 tests
  passed respectively. Shell syntax checks passed.
- Reused the verified Ubuntu base. Built the updated agent archive with
  `probe/linux/image.sh "$agent" "$cache" --cloud` and ran
  `GoldberryProbe linux-prepare "$images" "$tools"`. Staged the
  multi-project consumer with `probe/linux/fixture.sh "$project" --managed`.
  Ran `:app:goldberryBuildLinuxX64 --offline --configuration-cache`
  with a local worker archive, trusted SHA-256 and prepared image.
  Only the coordinator task ran on the host. The first guest build
  failed because the second C task claimed the directory containing
  the supporting library. The host retained the logs and returned no
  result. Declared individual files and gathered them with a separate
  `:app:installCounter` task. The next VM staged both and ran the JVM
  callback test, which returned 41. The project's Wrapper completed all
  13 tasks on the disposable disk in 33 minutes 17 seconds. Native Image
  built a 12.75 MiB executable. The native test returned 41 and the
  packaged counter returned 1. The host received both libraries, their
  descriptor, the executable, the test report and a matching receipt
  after shutdown. It never created the C build directory locally.
  Ran `probe/linux/check-result.sh` on a relocated copy of this guest
  build in a compiler-free VM. Normal launch, removal and restoration
  of the descriptor and support file passed. The recipe, Ubuntu base and
  overlay still passed `sha256sum -c SHA256SUMS`.
- Repackaged the worker with shutdown handling from launch through
  exit and redacted Wrapper logging in Gradle. Ran a second consumer
  on the same disk with the revised plugin and a prebuilt counter
  from the descriptor check. Used `fromModule` with an offline
  `local:support:1:linux-x64@zip`, filtered `linux/*.so` and stripped
  `linux`. Selected `libcounter.so` from the guest producer. The guest
  Wrapper executed all 13 tasks. The JVM and native tests returned 41
  and the staged executable returned 1. The fake token was absent from
  both host and Wrapper logs. The host checked the named executable
  and receipt and removed the staged workspace. Copied the returned
  distribution into a fresh job for `probe/linux/check-result.sh`.
  Relocation, removal and restoration of the descriptor and supporting
  library passed in a compiler-free VM. `sha256sum -c SHA256SUMS`
  passed for the recipe, Ubuntu base and prepared disk.
- Reran the fixed `--native` fixture on the GraalVM host through
  `:app:guestNativeCheck` with `-Pgoldberry.guest=true -Pgoldberry.job=linux-probe`.
  All 11 tasks passed, including both callback tests and the packaged
  smoke check. Ran `:build-logic:test --rerun checkLicenses checkMarkdown
  :example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
  -Dgoldberry.native.library=<local-linux-x64-library> --continue`.
  All 497 build-logic tests and both repository checks passed. The
  module-path Showcase painted three CPU frames. Repeated the plugin
  suite after updating the doctor to report the configured Wrapper task
  and TCG policy. The same 262 passed and 17 skipped. `git diff --check`
  passed.

**Open.** Qualify independent compiler provisioning, concurrent build
resource limits, additional hosts and guest targets, and the full
Native Build Tools application fixture inside a VM. The counter uses a
project-owned Native Image command.

### Native library descriptors

2026-12-17, Linux x64 working tree based on `679bb627`. Temurin
25.0.5.1, Gradle 9.9.3, GCC 15.2.0, GraalVM Community 25.4.4.1.1
and the private worker with Reims 11.1.90 under TCG.
[Consumer example](snapshot/goldberry-gradle-plugin.md#load-a-local-native-library) ·
[Decision](snapshot/adr/0821-native-library-names-resolve-from-a-movable-directory.md)

- With a private Gradle home, `--offline --no-daemon --max-workers=2
  -Pgoldberry.skipNative=true`, built `:native:gradle-plugin:jar
  :native:weaver:jar :core:jar :tooling:bom:generatePomFileForMavenPublication`.
  Ran `:core:test --tests dev.goldberry.platform.GoldberryNativeLibrariesTest
  :core:spotlessJavaCheck`. All five lookup tests and the formatting check
  passed. The tests cover target and version mismatches, relocation,
  an absent or relative root, malformed rows, missing files and links.
- The first TestKit launch exposed a task reference in the configuration
  cache. Passing the output directory provider fixed the issue.
  TestKit ran the Linux host with a Windows-only guest matrix, reused
  configuration and restaged changed files. A simulated Native Image
  compiler verified `nativeRun` uses `nativeDistribution` and changing
  the local library leaves `nativeCompile` up to date.
- Ran `:native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc :native:gradle-plugin:jar`. All tasks
  passed. The plugin suite passed 247 tests with 17 skips for published
  consumers and artifacts, release archives and Mac and Windows installers.
  The host test also checked that restricting the declaration to a guest
  leaves the staging task and root property out of a Linux launch.
- Ran `probe/run.sh "$build" "$bios" "$virt"`, packaged the worker
  with `probe/package.sh` and ran `probe/verify.sh "$app" tcg`.
  The agent checks rejected a missing or wrong-target descriptor.
  Both x86 and AArch64 test guests passed.
- Staged `probe/linux/fixture.sh "$job/workspace" --native`.
  On the Linux host ran the fixture Wrapper with GraalVM 25,
  `--offline --no-daemon --max-workers=1 -Pgoldberry.guest=true
  -Pgoldberry.job=linux-probe :app:guestNativeCheck`. The JVM and
  native tests printed 41 and the packaged counter printed 1.
  The image builder registered one downcall and one upcall.
  All eleven tasks passed. Copied `app/build/guest-result` to
  `$job/result` and supplied the existing kernel and boot ROMs.
  `probe/linux/check-result.sh "$app" "$job"` booted a compiler-free
  guest with the executable, descriptor and both shared libraries in
  a moved directory. The counter failed when the descriptor was only
  in the working directory and when the supporting library was absent.
  Restoring each file restored the application.
- Ran `:example:run -Pgoldberry.example.frames=3
  -Dgoldberry.backend.videoDriver=dummy -Dgoldberry.native.library=<local-linux-x64-library>
  checkLicenses checkMarkdown` with the same Gradle flags. The module-path
  Showcase painted three CPU frames and exited. Both repository checks
  and `git diff --check` passed.

See the [managed build](#managed-linux-x64-application-build) for the
cloud VM, repository sources and guest producers. Other desktop loaders
and installer formats remain open.

### Linux x64 cloud image

2026-12-17, Linux x64 working tree based on `679bb627`. Ubuntu 26.04,
Temurin 25.0.5.1, GraalVM Community 25.4.4.1.1, Gradle 9.9.3 and
the packaged Reims 11.1.90 libraries with TCG.
[Reproduction](../native/guest-engine/probe/README.md#prepare-a-linux-x64-cloud-image) ·
[Decision](snapshot/adr/0820-linux-builds-boot-snapshots-of-a-verified-toolchain-disk.md)

- Fetched the [20261215 release](https://cloud-images.ubuntu.com/minimal/releases/resolute/release-20261215/).
  Ran `gpgv --keyring /usr/share/keyrings/ubuntu-cloudimage-keyring.gpg
  SHA256SUMS.gpg SHA256SUMS` and `sha256sum -c --ignore-missing SHA256SUMS`.
  The signed manifest and 403728896-byte AMD64 disk passed. A second
  acquisition through the packaged Java worker produced the same digest.
  The launcher rejected a group-writable cache and a same-size disk
  with the wrong checksum before starting a VM.
- Ran `./gradlew --offline --no-daemon --max-workers=2
  -Pgoldberry.skipNative=true :native:gradle-plugin:jar :native:weaver:jar
  :core:jar :tooling:bom:generatePomFileForMavenPublication` with JDK 25,
  a private Gradle home and the shared dependency cache read-only.
  All 28 tasks were up to date.
- Ran `probe/linux/image.sh "$agent" "$cache" --cloud` with GraalVM.
  Two independently packaged agents produced identical tool archives.
  Extracted the CIDATA CD with `bsdtar`. Both `cloud-init schema -c user-data`
  and `cloud-init schema --schema-type network-config -c network-config`
  passed on the revised seed.
- Ran `GoldberryProbe linux-prepare "$images" "$tools"`. Early boots
  exposed incompatible tar options and a network wait on bare script
  input. The failed extraction powered off and never published a disk.
  A revised installer printed glibc 2.43 and the GraalVM version, ran
  the zlib check and signalled readiness before poweroff. The first
  job needed a writable snapshot directory. The worker now sets
  `TMPDIR` to the job directory. An additional provisioning boot under
  concurrent build load reached systemd emergency mode after a timeout
  waiting for the BOOT partition. Cancelled that attempt and left its
  staging directory unpublished.
- Ran `GoldberryProbe linux-cloud-job "$image"` from two new fixture
  directories using the two earlier prepared images. Both agents echoed
  the boot ID and ran the offline Wrapper with `:app:guestCheck`. All
  five tasks passed. Both jobs returned `app.jar`, `goldberry-core.jar`
  and the success report. The moved JAR printed `Goldberry counter = 1`.
  After each run `sha256sum -c SHA256SUMS` verified the recipe, Ubuntu
  file and overlay.
- Repackaged after setting the job's temporary directory and disabling
  the SSH socket, service and network wait for subsequent boots. Used
  the verified base in a fresh cache and ran `linux-prepare` twice with
  the same 894 MiB tool archive in the network-restricted sandbox.
  Both calls returned the same directory with a read-only 925 MiB
  overlay. The second call did not boot another installer. Ran
  `linux-cloud-job "$image"` from a fresh workspace with just `PATH`,
  `HOME` and `LC_ALL` in the environment. All five Gradle tasks passed.
  The guest powered off, the returned report named `:app:guestCheck`
  and `java -jar result/app.jar` printed `Goldberry counter = 1`.
  The recipe, backing file and overlay checksums still matched.
- Ran `probe/run.sh "$build" "$bios" "$virt"` with Temurin 25 and the
  existing shared engines. The ISO content, cache identity, failed
  installation, damaged disk, worker, agent and both architecture
  checks passed. Packaged with `probe/package.sh` and verified the
  relocated worker with `probe/verify.sh "$app" tcg`. Ran
  `python3 -B -m unittest discover -s native/guest-engine -q` and
  repeated for `native/guest-engine/probe/macos`. All 35 and 43 tests
  passed respectively. Shell syntax and `git diff --check` passed.
- Ran `./gradlew --offline --no-daemon --max-workers=2
  -Pgoldberry.skipNative=true :native:gradle-plugin:test
  --tests 'dev.goldberry.gradle.application.guest.*' checkLicenses checkMarkdown`.
  All 43 guest plugin tests passed with no skips. The licence and Markdown
  checks passed.

The [managed application check](#managed-linux-x64-application-build)
tracks the native counter and remaining cloud image checks.

### Linux native guest counter

2026-12-17, Linux x64 working tree based on `2b8b990e`. Ubuntu 26.04,
GraalVM Community 25.4.4.1.1, GCC 15.2.0, Gradle 9.9.3 and Reims
11.1.90 under TCG. [Reproduction](../native/guest-engine/probe/README.md#build-a-native-linux-counter) ·
[Agent and image decision](snapshot/adr/0818-a-guest-build-uses-a-private-agent-channel.md)

- Ran `python3 -B -m unittest discover -s native/guest-engine -q` with
  34 passes and repeated for `native/guest-engine/probe/macos` with
  43 passes. Checked the default JVM image and a native sysroot, a
  relocated agent path, application edits, compiler replacement,
  corrupt cache entries, directory permissions and isolation of
  Gradle user settings. Ran `bash -n` on the Linux scripts.
- Ran `probe/run.sh "$build" "$bios" "$virt"` with Temurin 25 and
  GraalVM Community 25. The process tests checked both approved
  task names, wrong task reports, missing execute permission, extra
  files, empty libraries, cancellation and nonzero Wrapper exit.
  Repackaged the existing libraries with `probe/package.sh` and ran
  `probe/verify.sh "$app" tcg`. Both payloads passed.
- On the host, staged the JVM and native fixtures separately and ran
  `./gradlew --offline --no-daemon --max-workers=1 -Pgoldberry.guest=true
  -Pgoldberry.job=linux-probe` with `:app:guestCheck` and
  `:app:guestNativeCheck` respectively. The native test printed 41
  and the moved application printed 1. The FFM registration covered
  a downcall and an upcall. The first simple boot check looked for the
  supporting library name in an error that named only the primary
  library. The revised `linux/check-result.sh` verifies failure and
  recovery by removing and restoring the supporting library inside
  the VM. The host-built application passed that check.
- Built the native initramfs twice with the same inputs using
  `probe/linux/image.sh "$agent" "$cache" --native`. Both calls selected
  the same 906 MiB file. A new VM used the cached image to run
  `:app:guestCheck` with additional dependencies on the C library build
  and `native-image --version`. It reported the expected GraalVM release,
  ran the JVM counter and powered off. The image checksum still matched.
- Started two `GoldberryProbe linux-job --native` runs with separate
  `fixture.sh <workspace> --native` directories and the **same** earlier
  919 MiB initramfs. The guest builds used the first version of the recipe,
  before narrowing the header set and adding cache lookup. Each ran
  the offline Wrapper's `:app:guestNativeCheck` and all nine tasks passed.
  Each compiler reported GCC 15.2.0, one downcall and one upcall. The
  test printed 41. In the second workspace only `NativeCounter.java`
  changed. The initial value changed from 0 to 1 and the expected
  application value from 1 to 3. Both jobs finished in about 65 minutes
  under TCG. Both emitted deprecation warnings for `--no-fallback`.
- Verified SHA-256 of the initramfs, kernel and both boot ROMs after
  both guests powered off. The two returned x86-64 ELF executables
  differed. `cmp` found identical shared libraries and reports.
  `readelf -d libcounter.so` listed `libsupport.so` and `$ORIGIN`.
  Ran `probe/linux/check-result.sh "$app" "$job"` on each returned
  directory. In separate compiler-free guests the applications printed
  1 and 3 respectively. Both failed with the supporting library removed
  and succeeded after restoration.
- Rebuilt the host native fixture without the obsolete `--no-fallback`
  option. All nine Gradle tasks and the isolated relocation check passed.
  Ran `./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true
  :native:gradle-plugin:jar :native:weaver:jar :core:jar
  :tooling:bom:generatePomFileForMavenPublication checkLicenses checkMarkdown`
  in a private Gradle home with the shared dependencies read-only.
  Those checks and `git diff --check` passed.

This fixture invokes the guest JDK's Native Image tool from Gradle.
See the [managed build](#managed-linux-x64-application-build) for
project task selection, the [NoCloud check](#linux-x64-cloud-image)
for the pinned OS and [descriptor checks](#native-library-descriptors)
for logical library lookup.
The private image uses local packages and a previously
verified JDK. Other distributions and other architectures remain open.

### Linux guest application job

2026-12-17, Linux x64 working tree based on `6738b309`. Temurin
25.0.5.1+2, Gradle 9.9.3 and the existing Reims 11.1.90 private ABI 1
libraries. [Agent decision](snapshot/adr/0818-a-guest-build-uses-a-private-agent-channel.md) ·
[Reproduction](../native/guest-engine/probe/README.md#run-an-offline-linux-application-job)

- Set `probe=native/guest-engine/probe`. Ran
  `"$probe/run.sh" "$build" "$bios" "$virt"` with Temurin and
  GraalVM Community 25.4.4.1.1. The workspace tests covered UTF names,
  executable bits, nested sources called `build`, links, path escapes,
  duplicate entries, lengths, truncation and checksum failure. A separate
  JVM checked the agent handshake, invalid log framing, Wrapper arguments,
  cancellation, exit status and incomplete output. PC and ARM worker
  startup, restart, concurrency and cancellation passed under TCG.
- With a private Gradle home and read-only dependency cache, ran
  `./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true
  :native:gradle-plugin:jar :native:weaver:jar :core:jar
  :tooling:bom:generatePomFileForMavenPublication :native:gradle-plugin:test --rerun`.
  The sandbox blocked Gradle's local lock socket. The offline run with
  loopback available passed 230 tests. The 17 skips require published
  fixture inputs, installer tools or the optional native counter check.
- Repackaged with `"$probe/package.sh" "$build" "$bios" "$virt" "$image"`
  from the existing three libraries and firmware. The jpackage warning
  about JDK modules also appeared in the earlier worker rehearsal.
  `"$probe/verify.sh" "$app" tcg` passed. The two Python suites
  (`python3 -B -m unittest discover -s native/guest-engine` and the same
  command with `-s native/guest-engine/probe/macos`) passed 21 and 43 tests.
- Used `apt-get download linux-image-7.0.0-48-generic=7.0.0-48.48`
  and `dpkg-deb -x` in a temporary directory. The kernel SHA-256 was
  `f913bd9c704ac8a5fc7f06603d8edc5f93714e9ebadade2a846c4cb0beb410a3`.
  Used the host's `qemu-system-data` Linux boot ROMs, static BusyBox,
  JDK and Wrapper distribution. Ran the linked `linux/fixture.sh`,
  `linux/image.sh` and packaged `linux-job` sequence. A short virtio
  read exposed a failed seek in the buffering layer. Reporting zero
  immediately available bytes keeps the agent on blocking reads.
- The non-root agent received the workspace over virtio, ran the offline
  Wrapper and completed `:app:compileJava`, `:app:weaveCatalog`, `:app:jar`,
  `:app:stageGuest` and `:app:guestCheck`. The counter printed
  `Goldberry counter = 1`. The VM powered off and the coordinator
  published `app.jar`, `goldberry-core.jar` and `report.txt`. The returned
  core JAR matched the host input byte for byte. Copied the three files
  to a directory with a space in its name. Ran `java -jar application/app.jar`
  there and saw the same counter output.
- Repeated the packaged boot with separate stand-in Wrappers. Exit 17
  preserved stderr and the status. Sending TERM to the supervisor during
  a sleeping job exposed an attempt to remove a running shutdown hook.
  After the fix both sides reported cancellation, the guest powered off
  and the launcher exited 143. Neither failed job published a result.
- Ran `./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true
  checkLicenses checkMarkdown`, `bash -n` for each probe script and
  `git diff --check`. All passed.

**Open.** The fixture uses one explicitly staged project and disposable
RAM filesystem. Qualify a reusable image with a pinned GraalVM, native
tests, FFM dependencies and a relocated native application. Check
general workspace selection, recursive dispatch prevention, Gradle
cancellation and cache reuse before exposing managed execution tasks.
No other guest or accelerator is qualified by this check.

### Guest worker control

2026-12-16, Linux x64 working tree based on `7eba5869`. Temurin
25.0.5.1+2, GraalVM Community 25.4.4.1.1+1.1 and Reims QEMU 11.1.90.
[Decision](snapshot/adr/0817-worker-control-stays-outside-the-engine.md) ·
[Probe](../native/guest-engine/probe/README.md#control-one-test-guest)

- Used `prepare.py --local` against the cached Reims sources, then
  `prepare.py --check`. The patched tree was
  `9eb86003de8d2ccd0e14ce799d46eac9a2b99918`. Ran
  `JOBS=3 native/guest-engine/build.sh "$reims" "$build"` offline.
  A terminated build shell left Ninja finishing in the background.
  After both invocations ended, moved aside the affected outputs and
  rebuilt 87 actions with a single Ninja. All three libraries matched
  the earlier SHA-256 digests. The dynamic symbol tables contained only
  `gb_engine_abi_version`, `gb_engine_capabilities` and `gb_engine_run`.
- Ran `python3 -B -m unittest discover -s native/guest-engine -v` and
  repeated with `native/guest-engine/probe/macos`. All 21 and 43 tests
  passed. These include the C adapter with a test entry point, invalid
  input, target feature masks and second-boot capture fixtures.
- Ran `probe/run.sh "$build" "$reims/pc-bios" "$virt"` with both JDKs.
  The fixture exercised ABI rejection, capability mismatch, UTF-8,
  re-entry, a missing echo, an unexpected native exit, malformed commands
  and a dropped client. The real PC and ARM test guests booted, restarted,
  ran in pairs, cancelled independently and powered down.
- Packaged with Temurin 25 using `probe/package.sh`, moved the image
  to a directory with a space and a non-ASCII name, then ran
  `probe/verify.sh "$app" tcg` with and without the firmware ZIP.
  Both passed. jpackage warned that it found no JDK modules. The runtime
  lists `java.base` and `dev.goldberry.guest.probe`.
- Drove the moved launcher's `session` command with pipes and a minimal
  environment. Inspected the PC engine without booting, refused HVF on
  Linux, then started a PC and ARM guest. After cancelling ARM, PC
  answered a ping and completed its serial handshake with exit zero.
  Killing a supervisor exposed a wait on the inherited error descriptor.
  Routing diagnostics through the supervisor fixed the lost-client test.
- With a private Gradle home and the dependency cache mounted read-only,
  ran `./gradlew --offline --max-workers=2 -Pgoldberry.skipNative=true
  :native:libgoldberry:checkPinnedRefs :native:gradle-plugin:test --rerun
  :native:gradle-plugin:check :native:gradle-plugin:validatePlugins
  :native:gradle-plugin:javadoc checkLicenses checkMarkdown :build-logic:test --rerun`.
  Gradle 9.9.3 passed 492 build-logic tests and 230 plugin tests.
  The 17 skips need staged repositories, release archive checksums,
  the optional native counter rebuild or other desktop installer tools.
  `bash -n` on the build and probe scripts and `git diff --check` passed.

**Open.** Run the signed build under Apple Silicon HVF. No public toolkit
ABI or classifier changed. The private ABI still needs a Mac build.
The [Linux application job](#linux-guest-application-job) exercises the
separate agent. Public Gradle execution remains open.

### macOS second boot under TCG

2026-12-16, Linux x64, macOS 27.3 (26C62), Ambrosia 0.1.3, four
emulated ARM CPUs and 8 GiB of RAM. No guest network or graphics device.
[First boot](#macos-first-boot-under-tcg) ·
[Private capture](../native/guest-engine/probe/README.md#observe-the-next-boot)

- Reviewed the finalized disk's Update volume read-only. The first-boot
  `mo.log` records issues dropping keys, then successful D-key revocation
  on lines 202–203, Data creation with result zero and final fixup.
  The summary gives POSIX error zero without identifying the failing
  operation. A separate progress UI warning precedes reboot. The Data
  volume is marked unencrypted. No secure erasure claim follows from
  the log or the second boot.
- Copied the six finalized files to a private directory on ext4. Checked
  separate inodes, single links and byte equality with `cmp` before
  boot. A separate digest comparison against the running copy observed
  writes to both writable disks. The original remained outside the VM.
- Used a development JDK 25 harness and the previous optimized shared
  engine with a local QMP socket. Verified the firmware metadata and
  captured only the 640 × 1136 fallback frame. The bar advanced to
  about halfway and remained there at ten minutes. The shell exited
  while the engine continued. Sent QMP `quit` and confirmed the worker
  had stopped before inspecting its disposable disk.
- A private read-only inspector built with the pinned `reims-apfs` code
  found a paired Data volume with 9,150 files and 3,970 directories.
  The launchd log recorded successful WindowServer and loginwindow starts.
  Services were still starting near the end of the log. No Setup Assistant
  launch, new user account, setup-completion marker or crash report was
  established. Seventeen compressed unified-log chunks were undecoded.
- Repeated through the packaged ABI v1 launcher with
  `probe/verify.sh "$app" tcg "$firmware" --second-boot "$vm" "$output" --seconds 150`.
  A previous read-only scan held a shared lock. The observer refused
  to start until that scan stopped. The run passed the blank-media
  check, private copy comparison, handoff, display metadata check, QMP
  capture and shutdown. The image showed a boot bar. The observer
  removed its temporary disks and retained private logs and a PPM.
- Rechecked all six source files after the two runs. SHA-256 digests,
  sizes, inode numbers, link counts, modification times and change times
  matched the baseline. Removed the independent development VM.

**Open.** Verify a working display and input path and observe Setup
Assistant directly. This evidence establishes neither a boot hang nor
interactive readiness. Account creation, agent startup, application
builds and the signed HVF path need independent checks.

### macOS first boot under TCG

2026-12-16, Linux x64 working tree based on `7eba5869`. Intel Core
i7-4790K, Temurin 25.0.5.1, shared Reims QEMU 11.1.90, Ambrosia 0.1.3
and `reims-restore 2026-12-16.2b6b3c5`. Four emulated ARM CPUs, 8 GiB
RAM, no graphics device or guest network.
[P0-05](gradle-plugin-progress.md#managed-guest-builds) ·
[Worker decision](snapshot/adr/0815-each-shared-engine-runs-in-a-fresh-worker.md) ·
[Run the probe](../native/guest-engine/probe/README.md#boot-a-prepared-vm)

- Copied all eight [prepared files](#local-macos-image-preparation)
  privately on ext4. Compared lengths and SHA-256 digests against the
  unbooted original and verified distinct inodes and single links.
  Before boot, both disks reported macOS 27.3 (26C62) and the System,
  Preboot, Recovery and Update roles. No Data volume was present.
- Ran `probe/verify.sh "$app" tcg "$firmware" --first-boot "$restore" "$copy"`.
  The unoptimized engine reached kernel handoff but hit its 30-minute
  hang guard during template migration. The worker exited with status
  137. The stopped disk contained a partial Data volume. No finalization
  ran. Preserved the diagnostic findings and started over on a fresh
  copy of the original.
- Rebuilt the pinned shared libraries with `JOBS=3` and Meson
  `-Doptimization=2`. Packaged the updated JDK 25 worker. The TCG
  guard now allows 60 minutes, and a virtual thread reads the power
  management trace alongside the serial output. The second test passed
  the empty-media check, loaded the restored VM's configuration and
  kernel collection, observed the handoff and saw PSCI `SYSTEM_RESET`.
  The worker exited with status 0 under `-no-reboot`. `finish-eacs`
  succeeded without a second boot. The recovery files were consumed
  and `first-boot-complete` recorded the revision and TCG.
- After the worker stopped, used `apfs-cat` and a read-only inspector
  built from the pinned `reims-apfs` crate. Verified 27.3 (26C62),
  new Data and VM roles, a Data volume in the System volume group
  with 8,955 files and 3,755 directories, and no outstanding first-boot
  request on Preboot. Both auxiliary images agreed after stripping the
  header. The EAN header CRC passed and the entry count rose from one
  to three. The machine identifier and configuration matched the
  originals. The finalized directory occupies about 25.1 GiB.
- Rehashed the entire unbooted original after the test. All eight
  SHA-256 digests, lengths, inodes, modification and change times
  and the directory listing matched the baseline. The completed copy
  has private files and an independent inode for each.
- Ran `python3 -B -m unittest discover -s native/guest-engine -v`
  and repeated for `native/guest-engine/probe/macos`. All 17 and 35
  tests passed. Ran `probe/run.sh` with both payloads and
  `probe/verify.sh "$app" tcg`. The Java checks include a power-off
  that must fail reset verification. Both guest architectures passed
  shutdown, restart and parallel worker checks. With JDK 25, Gradle
  9.9.3, `--offline -Pgoldberry.skipNative=true` and a private Gradle
  cache, `:build-logic:test --rerun` passed 492 tests.
  `:native:libgoldberry:checkPinnedRefs`, `:native:gradle-plugin:check`,
  `:native:gradle-plugin:validatePlugins`, `:native:gradle-plugin:javadoc`,
  `checkLicenses`, `checkMarkdown`, `bash -n` on the build and probe
  scripts, and `git diff --check` passed.
- **Guest warnings.** The Update volume's `mo.log` reports an issue
  dropping keys and an unavailable progress UI. It also records successful
  D-key revocation, Data creation, final fixup and reboot. This test
  establishes first boot only. It provides no assurance of secure key
  erasure, subsequent login or application readiness.

The [second-boot investigation](#macos-second-boot-under-tcg) covers the
warning and the next startup. **Open.** Confirm Setup Assistant and
verify the [signed HVF path](#ambrosia-firmware-and-macos-restore)
independently on Apple Silicon. Account setup, the guest agent and a
native application build have separate acceptance checks.

### Local macOS image preparation

2026-12-16, Linux x64 working tree based on `7eba5869`.
[P0-05](gradle-plugin-progress.md#managed-guest-builds) ·
[Image preparation](../native/guest-engine/probe/README.md#prepare-the-disks) ·
[Planning decision](snapshot/adr/0813-guest-plans-keep-host-tasks-independent.md)

- Temurin 25.0.5.1, private Gradle home, Gradle 9.9.3 with
  `--offline -Pgoldberry.skipNative=true`. Ran
  `:native:gradle-plugin:test --tests '*GuestDoctorTest' --rerun`
  followed by `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc :native:gradle-plugin:jar`.
  230 passed. The 17 skips cover staged repositories, release checksums,
  the optional GraalVM counter rebuild and platform-specific installers.
  TestKit selected Linux without a warning. Selecting macOS with no
  directory or a missing file warned. Supplying the last file cleared
  the warning on configuration cache reuse.
- Ran `python3 -B -m unittest discover -s native/guest-engine/probe/macos -v`.
  The 32 tests passed. Fixtures prepared the disk separately and handed
  the same files to first boot without a second restore. The tests also
  cover a busy VM, hard-linked disks, a second installer, persisted
  restore counters and warnings for both local and downloaded IPSWs.
- The pinned restore tool listed Apple's UniversalMac 27.3 (26C62).
  Continued the download with HTTP byte ranges after the initial
  transfer slowed. The assembled 25,967,679,363 bytes matched the
  catalogue SHA-1 and the Apple CDN SHA-256
  `4a7db30fe135832b8955753c21722894324640f6cf772a5cb7522cda31d9cb87`.
  `reims-restore inspect "$ipsw"` recognized both VirtualMac identities.
- Ran `python3 -B native/guest-engine/probe/macos/restore.py "$tool" "$vm" --ipsw "$ipsw"`
  with `reims-restore 2026-12-16.2b6b3c5`. Apple issued the tickets. The
  command wrote a 64 GiB sparse disk, auxiliary storage, identity,
  configuration and three recovery files. The private directory used
  50.04 GiB on ext4 including the second sparse disk. No VM was started.
- Checked that both GPT headers and partition arrays passed their CRCs
  and agreed. Found APFS superblocks on the iBoot, main and recovery
  partitions. Checked the auxiliary images against each other and the
  machine ID and configuration formats. Built the pinned `reims-apfs`
  example with `cargo build --offline --locked --release -p reims-apfs --example apfs-cat`
  and the restore crate's `--manifest-path`. Read
  `/System/Library/CoreServices/SystemVersion.plist` from `disk.img`.
  Its version and build matched the IPSW. The reader listed Macintosh HD,
  Preboot, Recovery and Update. The Data volume and `first-boot-complete`
  were absent as expected.
- A separate offline project loaded the rebuilt plugin JAR and ran
  `goldberryDoctor --targets=macos-arm64 --configuration-cache` with
  and without `-Pgoldberry.macos.image="$vm"`. The warning cleared
  for the real VM on configuration cache reuse. A directory with only
  partial files warned. No machine ID or image path appeared in the output.
  The 17 engine tests, `probe/run.sh` and the packaged TCG firmware
  check also passed. `:build-logic:test --rerun` passed all 492 tests.
  `:native:libgoldberry:checkPinnedRefs`, `checkMarkdown`, `checkLicenses`
  and `git diff --check` passed.

The [signed first boot](#ambrosia-firmware-and-macos-restore), account
setup and build agent checks remain open.

### Ambrosia firmware and macOS restore

2026-12-16, Linux x64 working tree based on `7eba5869`.
[P0-05](gradle-plugin-progress.md#managed-guest-builds) ·
[Worker decision](snapshot/adr/0815-each-shared-engine-runs-in-a-fresh-worker.md) ·
[Rehearsal](../native/guest-engine/probe/README.md#create-a-macos-vm)

- Reproduced the old VMApple startup failure through JDK 25 FFM. The
  AES device could not use AES-128 in ECB mode. Extracted Ubuntu's
  `nettle-dev` 3.10.2-1 into a private build directory and used the
  installed runtime. Ran `JOBS=6 native/guest-engine/build.sh "$reims" "$build"`
  against the [pinned checkout](../native/guest-engine/README.md). Both
  system engines and the image tool built and exported only `main`.
- Ran `python3 -B -m unittest discover -s native/guest-engine -v` and
  repeated with `-s native/guest-engine/probe/macos`. All 17 and 26 tests
  passed. They include failed digest, identity, signing, launch and
  finalization checks. Restore tests use local process fixtures.
  Ran `bash -n` on the build and probe scripts.
- Assembled `virt.S` with LLVM 21. On Temurin 25.0.5.1+2 and GraalVM
  CE 25.4.4.1.1+1.1 ran `probe/run.sh "$build" "$reims/pc-bios" "$work/virt.bin"`
  and packaged each worker with `probe/package.sh`. Moved each app into a
  path with spaces, a comma and Greek text. The [packaging warning](#packaged-guest-worker)
  recurred on Temurin. Both passed `probe/verify.sh "$app" tcg` and
  `probe/verify.sh "$app" tcg "$work/ambrosia.zip"`. Ambrosia 0.1.3
  reported four CPUs, 8 GiB and the expected ECID. It read the empty
  partition table before the parent requested exit. The Java fixtures
  reject that response for an installed guest.
- The private pkg-config directory introduced a temporary ELF run path.
  Relinked with the system soname `-l:libnettle.so.8` and repackaged
  the Temurin worker. `readelf -d` and `ldd` confirmed all three
  libraries use the system Nettle without RPATH or RUNPATH. Both TCG
  checks passed again from the ignored `build/guest-engine/` directory.
  The verifier refused the raw firmware in place of its ZIP and rejected
  an HVF restore on Linux before creating a VM or a download cache.
- Built [reims-restore](https://github.com/steelbrain/reims-vgpu/tree/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-restore)
  with the same QEMU gitlink. The host Rust 1.93.1 was too old. Used
  SHA-256-checked Rust 1.98.1 and Cargo in a temporary prefix. Ran
  `cargo build --release --locked --offline` in the restore workspace
  via `--manifest-path` and replayed the build with
  `CARGO_NET_OFFLINE=true python3 -B native/guest-engine/build_restore.py --local "$source" "$copy"`.
  Both tools reported `2026-12-16.2b6b3c5`. Ran
  `cargo test --workspace --locked --release` with the same manifest.
  157 passed including the doc test. The live signing test was ignored.
  `reims-restore list --cache "$work/restore-cache"` read Apple's
  catalogue. Passing a non-IPSW ZIP to `restore` failed for lack of
  a build manifest and left no disks. No IPSW download or personalization ran.
- Gradle 9.9.3, private cache, Temurin 25, `--offline -Pgoldberry.skipNative=true`.
  The plugin's `check`, `validatePlugins` and `javadoc` were up to date.
  `:native:libgoldberry:checkPinnedRefs` passed. The
  [module-path launch](#build-and-test-selection) with the existing Linux
  x64 library and dummy driver painted three CPU frames.
  `:build-logic:test --rerun` passed all 492 tests. `checkMarkdown`,
  `checkLicenses` and `git diff --check` passed.

**Open.** Run the [signed launcher checks](#packaged-guest-worker) and
the [fresh VM rehearsal](../native/guest-engine/probe/README.md#create-a-macos-vm)
on an eligible Apple Silicon Mac. Record the host and guest builds,
signature type, accelerator, kernel handoff, first reset, finalizer result
and completion marker. Keep personal identifiers and disks local. A
firmware run alone leaves P0-05 open. Setup Assistant, a guest agent and
an application build require separate evidence.

### Packaged guest worker

2026-12-16, Linux x64 working tree based on `2df7059d`.
[Progress](gradle-plugin-progress.md#managed-guest-builds) ·
[Decision](snapshot/adr/0815-each-shared-engine-runs-in-a-fresh-worker.md) ·
[Package and run](../native/guest-engine/probe/README.md#package-the-worker)

- Ran `python3 -B -m unittest discover -s native/guest-engine -v` and
  repeated with `-s native/guest-engine/probe/macos`. Nine tests in each
  passed. Host selection, Apple tools, entitlement and signing failures
  used fixtures. With LLVM 21, built five arm64 Mach-O fixture dylibs and
  verified that staging relocated the dependencies and removed run paths.
- Replayed the [pinned checkout](../native/guest-engine/README.md#prepare-the-source-and-output-directories)
  offline with `prepare.py --local`. Used the Python wheels from the
  [earlier build](#shared-engine) and ran
  `JOBS=5 native/guest-engine/build.sh "$reims" "$build"`.
  Reconfigured and relinked both system engines and the image tool.
  All three QEMU 11.1.90 libraries exported only `main`.
- Assembled `virt.S` with LLVM 21's `llvm-mc` and `llvm-objcopy`.
  Ran `probe/run.sh` with the source fixtures and with both guest images.
  On Temurin 25.0.5.1+2 and GraalVM CE 25.4.4.1.1+1.1, ran
  `probe/package.sh "$build" "$reims/pc-bios" "$build/virt.bin" "$work/image"`,
  moved the application into a directory with spaces, and ran
  `probe/verify.sh "$moved" tcg`. Both packages booted the x86 and
  AArch64 payloads, exchanged serial data, shut down, restarted and ran
  two workers per architecture with no developer JDK on the path.
- The initial Linux package inherited `_JPACKAGE_LAUNCHER` on relaunch.
  Each child now removes that internal marker to read its own options.
  Temurin's packager warned that it found no JDK modules. The generated
  runtime's `release` file lists `java.base` and `dev.goldberry.guest.probe`.
  Linux refused `hvf`, an unknown command and a missing AArch64 library.
  Restoring the library restored the successful boot.
- Compiled the probe with `javac --release 25 -Xlint:all -Werror`.
  The only restricted FFM calls are in the module's native entry method.
  With Gradle 9.9.3 and a private offline cache, `:build-logic:test --rerun`
  passed all 492 tests. `:native:gradle-plugin:check`, `validatePlugins` and
  `javadoc` were up to date. `:native:libgoldberry:checkPinnedRefs`,
  `checkMarkdown`, `checkLicenses` and `git diff --check` passed. The
  [module-path launch](#build-and-test-selection) painted three CPU frames.

**Open.** Run the [Apple Silicon build](../native/guest-engine/README.md#build-on-apple-silicon)
and check the moved application with both `tcg` and `hvf` on a Mac
reporting `kern.hv_support=1`. Record the OS, SDK, JDK, signature type,
launcher entitlements, loader paths and both serial checks. Verify the
Darwin constructor thread. Repeat with the distribution signature on a
clean Mac. Neither the Linux host nor Mach-O fixtures establish that
evidence. Ambrosia and a full guest application build remain separate.

### Managed guest toolchain and engine

2026-12-16, working tree based on `079f03b1`, Ubuntu 26.04.1 x64,
GCC 15.2.0. These are independent host checks. No managed guest has
compiled an application. [Progress](gradle-plugin-progress.md#managed-guest-builds) ·
[Compiler decision](snapshot/adr/0816-one-plugin-owns-the-native-tasks-in-each-project.md) ·
[Worker decision](snapshot/adr/0815-each-shared-engine-runs-in-a-fresh-worker.md)

#### Compiler and Wrapper

- Built the Java 17 plugin with Temurin 25.0.5.1+2 and Gradle 9.9.3.
  Used a private Gradle home, `--offline -Pgoldberry.skipNative=true`
  and a local Maven mirror for the new GraalVM test dependencies.
  Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc
  :native:gradle-plugin:jar`. 228 passed including 29 guest tests. The
  17 skips cover staged repositories, release archives, the native counter
  and installer platforms. `:build-logic:test --rerun` passed 488 tests.
  `:native:libgoldberry:checkPinnedRefs`, `checkLicenses`, `checkMarkdown`
  and `git diff --check` passed.
  The [module-path launch](#build-and-test-selection) with the local Linux
  x64 library and dummy driver painted three CPU frames.
- Matched the four archive names and SHA-256 values against
  [GraalVM Community 25.4.4.1.1](https://github.com/graalvm/graalvm-ce-builds/releases/tag/graal-25.4.4.1.1)
  and its checksum files. Downloaded the Linux x64 tarball and verified
  it with `sha256sum`. All 731 regular files matched the installed GraalVM
  CE 25.4.4.1.1+1.1 (JDK 25.0.4.1.1+1) used for Native Image.
- The [two-project fixture](../native/gradle-plugin/src/test/fixtures/native-tools/README.md)
  used a local Goldberry BOM and weaver, the rebuilt plugin JAR and
  [Native Build Tools 1.1.21](https://github.com/graalvm/native-build-tools/releases/tag/1.1.21).
  Ran its SHA-256-checked Gradle 9.1.0 Wrapper twice with
  `--offline --configuration-cache :app:goldberryDoctor :app:nativeRun :app:nativeTest`.
  The first rehearsal exposed a private record constructor that Gradle
  9.1 could not restore. With the private action class, the second run
  reused configuration. The root kept its host distribution. The app
  wrote all four weaving stamps, built and launched `qualified` and
  passed its JUnit 6.1.3 test on the JVM and in the test image. A clean
  copy with the Gradle 9.9.3 Wrapper passed `:app:goldberryDoctor :app:nativeRun`.
- A standalone Gradle application also ran `nativeRun` on 9.1.0, 9.2.0
  and 9.9.3, and `nativeTest` on 9.9.3. With a Temurin daemon on 9.1.0,
  no `GRAALVM_HOME` and the GraalVM SDK in `org.gradle.java.installations.paths`,
  `javaLauncher.set(...)` selected GraalVM and ran the executable.

#### Shared engine

- Followed the [Linux build recipe](../native/guest-engine/README.md#build-on-linux)
  with Python 3.14.4, Meson 1.10.1 and Ninja 1.13.2. Supplied pip and wheel
  from extracted Ubuntu packages on `PYTHONPATH` for the build virtual
  environment. `python3 -B -m unittest discover -s native/guest-engine -v`
  passed five checks. Online preparation and `prepare.py --local` produced
  the same [locked tree](../native/guest-engine/sources.ini), including the
  wrap definitions for `dtc` and `keycodemapdb`. Confirmed all four UTM
  reference commits are ancestors of the pinned revision.
- Linked the two QEMU 11.1.90 system libraries and image tool with TCG
  enabled and modules and plugins disabled. `nm -D --defined-only`
  showed only `main` from each. Meson rejected a non-PIC configuration.
- Ran `native/guest-engine/probe/run.sh "$build" "$reims/pc-bios"` on both
  Temurin and GraalVM JDK 25. The C argument, return and process exit
  tests passed. All three libraries returned their version. An x86
  boot sector replied over serial and shut down via ACPI. Two fresh
  workers reached readiness together and echoed different tokens.
  The second continued after the first exited.
- Repeated with the [AArch64 guest](../native/guest-engine/probe/README.md#optional-aarch64-guest)
  as the third argument on both JDKs. Used LLVM 21's C API to assemble
  `virt.S` because `llvm-mc` was unavailable. Checked `readelf -r` for
  relocations and extracted the 44-byte payload with
  `objcopy -I elf64-little -O binary -j .text virt.o arm.bin`.
  AArch64 TCG passed serial echo and PSCI poweroff on the Linux x64 host.

**Open.** Qualify the remaining archives and actual guest toolchains,
including launcher conflicts and a moved Goldberry desktop application.
Supply the compiler in guest builds that lack it. Exercise the versioned
adapter, OS provisioning, KVM, signed Apple Silicon worker with HVF,
Reims virtual GPU and Ambrosia boot. No QEMU binary ships in the plugin.

### Managed guest planning

2026-12-16, Linux x64, working tree based on `657fe56a`. Used Temurin
25.0.5.1, Gradle 9.9.3, a private Gradle home and
`--offline -Pgoldberry.skipNative=true`.
[Progress](gradle-plugin-progress.md#managed-guest-builds) ·
[Decision](snapshot/adr/0813-guest-plans-keep-host-tasks-independent.md) ·
[Roadmap](gradle-plugin-building-plan.md#17-implementation-roadmap-and-work-packages)

- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc`.
  219 passed, including 24 guest tests. The 17 skips cover staged
  consumer repositories, bundled release checksums, the optional native
  counter rebuild and platform-specific MSI and DMG checks.
  `:build-logic:test --rerun` passed all 481 tests. `checkMarkdown`
  and `checkLicenses` passed.
- The two TestKit scripts run `:app:goldberryDoctor
  --targets=linux-arm64,windows-x64 --configuration-cache` and repeat
  with a Linux x64 filter. Both schedules reused their configuration.
  The host producer fails on realization and remained untouched.
  The doctor observed a new local entry without reconfiguring the project.
  A missing required variant and a disabled target failed as expected.
  The local source check accepted a relative library alias and rejected
  links that resolved outside the source directory or project.
- Ran `:native:gradle-plugin:jar` and loaded the JAR in a separate Groovy
  project using the cached Gradle 9.2.0 distribution on JDK 25. Its
  `goldberryDoctor --offline --configuration-cache` reported all four
  targets and the project's own Gradle 9.9.3 Wrapper. Two invocations
  with `--targets=linux-arm64,windows-x64` ran only those two checks
  and reused the configuration on the second invocation.
- The [module-path launch](#build-and-test-selection) ran with
  `-Dgoldberry.native.library=<local linux-x64 libgoldberry.so>` and
  painted three CPU frames with the dummy driver.
- **Follow-up.** See the [toolchain and engine checks](#managed-guest-toolchain-and-engine)
  for the host rehearsal, archive pins, worker restart and isolation.
  Wrapper execution inside an OS guest and guest-produced libraries remain open.

### Single Gradle plugin marker

2026-12-16, Linux x64, working tree based on `e4c24585`, Temurin
25.0.5.1 and Gradle 9.9.3. Used a private Gradle home with
`--offline -Pgoldberry.skipNative=true`.
[Decision](snapshot/adr/0785-one-gradle-application-plugin-owns-desktop-launches.md) ·
[Release procedure](releasing.md#gradle-plugin-publication)

- Ran `publishToMavenLocal :native:gradle-plugin:validatePlugins` with
  the five [rehearsal input directories](releasing.md#rehearsing-locally)
  and a fresh local Maven repository. Reused the local Linux x64 libraries
  and cross-platform fixtures. Ran `-p native/gradle-plugin/portal
  publishToMavenLocal` with that repository, its native checksum manifest
  and a second empty output repository.
- Inspected both repositories. Each had one marker POM and one Gradle
  descriptor for `dev.goldberry.application`. The implementation, source
  and Javadoc JARs matched byte for byte. The implementation contained the
  weaving tasks and native checksums. No standalone weaving plugin class
  or marker remained. Parsed both workflow YAML files and checked each
  shell step with `bash -n`.
- Inspected `:native:gradle-plugin:publishToMavenCentral --dry-run` in
  release mode with `-Pgoldberry.release=true -Pgoldberry.releaseTag=v2026.4`.
  Only the application marker and implementation were scheduled for upload.
  All publication tasks were skipped.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc`
  with the staged Central, Portal and portable consumer repositories
  and `-Pgoldberry.consumer.offline=true`. 208 tests passed. Both
  Groovy and Kotlin consumers wove libraries and ran the counter. The
  standalone plugin request failed resolution as expected. The Windows
  MSI and macOS DMG checks and the optional GraalVM rebuild were skipped.
- Ran `:build-logic:test --rerun checkMarkdown checkLicenses
  :native:libgoldberry:checkPinnedRefs`. All 481 build-logic tests passed,
  including Portal checks that reject additional plugin descriptors.
  The [module-path launch](#build-and-test-selection) painted three CPU
  frames with the dummy driver and local Linux x64 libraries.
  `mdbook build book` passed.
- Public publication and the hosted rehearsal remain
  [open](#hosted-follow-up). Earlier records of two markers below describe
  the versions under test on those dates.

### Gradle Plugin Portal rehearsal

2026-12-15, Linux x64, working tree through `e4c24585`, Temurin 25.0.5.1
and Gradle 9.9.3. Used a private Gradle home and a read-only dependency
cache. Fetched the official Plugin Publish 2.2.1 and compatibility 1.1.0
plugins. Rehearsed offline with local Linux inputs and cross-platform
fixtures. [Procedure](releasing.md#rehearsing-locally) ·
[Progress](gradle-plugin-progress.md#gradle-plugin-portal)

- Staged the plugin in a copy of the toolkit repository using
  `:native:gradle-plugin:publishToMavenLocal` with the five artifact
  directories and `-Pgoldberry.skipNative=true`. The first separate
  publisher resolved itself when given the same project name as the
  implementation. Gave it a distinct name and set the Maven artifact ID
  from the registry. The new validation also caught a build missing the
  native checksum file. Declared that file explicitly as a resource.
- With a fresh output directory, ran `:native:gradle-plugin:jar` with
  the archive inputs, without them and with them again. Checked that
  `SHA256SUMS` followed the selection. Repeated in local release mode
  with `-Pgoldberry.release=true -Pgoldberry.releaseTag=v2026.4` and
  `:native:gradle-plugin:test --tests '*NativeReleaseArchivesTest'`.
  The manifest in the JAR matched all seven ZIPs. No tag was created.
- Ran `./gradlew -p native/gradle-plugin/portal publishToMavenLocal`
  against the local snapshot and staged checksums with a separate
  `maven.repo.local`. Only the application marker appeared. Compared
  implementation, source and documentation JARs byte for byte. Checked
  Java 17 class files, module variants and the configuration cache flag.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc`
  with the Central, portable and Portal test repositories. 212 tests
  passed. Native MSI and DMG tests and the optional GraalVM rebuild
  were skipped. After the resource change, repeated local publication
  and the 12 workflow consumer checks. All passed. Both DSLs ran the
  counter using separate plugin and library repositories. An empty
  plugin repository failed resolution in each.
- Checked the `publishPlugins --validate-only` task graph with
  `--dry-run` for the matching tag. A mismatched tag and an attempt to
  validate a local snapshot both failed before contacting the API.
  Confirmed that the publisher selected the three staged JARs and the
  expected implementation coordinate. Checked the submission task
  graph with `--no-validate-only --dry-run`.
  Parsed both workflow YAML files and ran `bash -n` on their shell
  steps. Built the guide with `mdbook build book` and checked that
  consumer guides no longer name the standalone weaving plugin.
- The [module-path launch](#build-and-test-selection) painted three
  Showcase frames with the dummy driver and local Linux libraries.
  Ran `:build-logic:test --rerun checkMarkdown`. All 479 tests passed.
  The Linux lane's Markdown check flagged three hard breaks in
  `docs/goldberry-default-theme-design-review.md`. Changed their trailing
  spaces to backslashes. The repeat passed, as did `checkLicenses`
  for 29 components and `:native:libgoldberry:checkPinnedRefs` for
  CMake and 16 workflows.
- Open checks require the hosted Release rehearsal, a public tagged
  release, authenticated Portal validation, authorized submission and
  verification in fresh consumers after approval. No credentials were
  supplied and no external artifacts were published.

### Gradle application and IDE plugin acceptance

Use the [standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
and a clean Gradle user home for each consumer. The
[plugin plan](gradle-plugin-plan.md) lists the remaining targets.

1. **Portable distributions and executables.** On Windows x64, macOS
   AArch64 and Linux AArch64, run the Linux-built JVM ZIP with JDK 25.
   Verify first-thread startup on macOS. With GraalVM for JDK 25 and
   the host linker, run `nativeCompile` and `nativeRun`. Edit the model
   and CSS, rebuild and check the bound action and styling. Verify the
   Linux AArch64 executable on ARM hardware before advertising support.
   [Showcase matrix](../.github/workflows/showcase.yml)
2. **Resource loading.** With `--exact-reachability-metadata`, verify that
   the core loader can proceed from its first named-module resource lookup
   to the classifier classpath. GraalVM 25.4.4.1.1 stopped at the first lookup.
3. **Hosted builds and publication.** Test the
   [live runner matrix](gradle-plugin-plan.md#collect-executables-from-live-runners)
   with successful, unavailable and failed targets. Check executable
   permissions, checkout SHA and smoke results. Verify the single
   application marker through the [publication procedure](releasing.md#gradle-plugin-publication).
4. **IDE compatibility and editor.** Install a single ZIP on compatible
   IDEA and OpenIDE builds. Check KDL parser support against the corpus,
   incomplete edits and both distributions. In both IDEs, navigate from
   `press="counter.press"` to the action and render offscreen with the
   project JDK. Compare valid and invalid parser fixtures with the actual
   parser and inflater. Include partial documents, slashdash comments,
   repeated keys, parent-read attributes, a custom widget and actual
   Showcase documents. From `.primary`, Find Usages returns the matching
   token in `class="primary compact"` and the Java argument. It excludes
   comments, an unrelated label and the other module's unreferenced
   stylesheet. Go to Declaration lists applicable light and dark variants.
5. **Project wizard and launch.** Use the same starter in IDE tests and
   command-line CI. Run the generated Gradle wrapper outside either IDE,
   including on Windows. From both IDEs, check that JVM run
   increments the counter and JVM debug hits a breakpoint in the action.
   Launch the fresh native executable and check its button updates the label.
   Smoke-test native launch on supported hosts.
6. **Preview and release.** In both IDEs, check that unsaved CSS changes
   update the screen. Breaking KDL retains the last image with a source-linked
   diagnostic. Fixing it clears the error. Compare fixed-size light and dark
   renders to the same fixture in a headless test. Check that missing renderer
   dependencies name the appropriate module and classifier. Run Plugin
   Verifier for the IDEA build range and install the release ZIP in both IDEs.
   Repeat the counter workflow with optional CSS support disabled.
   [Plugin Verifier](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html) ·
   [IDE plugin plan](ide-plugin-plan.md)

### Native build console and tool events

2026-12-15, Linux x64, working tree based on `8286043f`. Used Temurin
25.0.5.1, Gradle 9.9.3, GraalVM CE 25.4.4.1.1, a private Gradle user home
and `--offline -Pgoldberry.skipNative=true`.
[Progress](gradle-plugin-progress.md) ·
[Console modes](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs)

- Checked the seven existing rehearsal ZIPs with `sha256sum --check
  --strict SHA256SUMS`. Reconstructed the five input directories and ran
  `publishToMavenLocal -Dmaven.repo.local=<temporary-repository>` with
  the [rehearsal properties](releasing.md#rehearsing-locally). The rebuilt
  ZIP manifest matched the original. Other platforms include fixtures.
- Ran focused plugin tests for downloads, hosted collection, packaging
  and progress. TestKit caught a logging service that was unavailable
  when Gradle isolated the task listener parameters. Creating the
  console at execution through Gradle's object factory fixed it.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc`
  with both consumer repositories pointing at the local staging area,
  `-Pgoldberry.consumer.offline=true`, the five archive inputs and
  `-Pgoldberry.consumer.graalvmHome=<GraalVM>`. 207 tests passed,
  including the published counter rebuilds and tracing. Only the
  platform-native MSI and DMG checks skipped on Linux.
- Ran the Groovy [counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
  against that repository with dynamic linkage, external resources and
  the local archive directory. Ran `goldberryPackageTargets
  -Pgoldberry.targets=linux-x64 --configuration-cache --build-cache
  --console=rich` and repeated with `--console=plain`. The first build
  recorded 40 events for 11 steps, all eight compiler phases and six
  installer exits. Local smoke evidence was skipped. The plain build
  reused the configuration, reported seven up-to-date tasks and recorded
  25 events under a fresh ID. Both streams had one outcome per step.
- Checked the collected DEB with `sha256sum --check`, extracted it with
  `dpkg-deb --extract` and ran the relocated `hello -Djava.io.tmpdir=/dev/null
  --smoke` from `/` with `TMPDIR=/dev/null`. The counter passed.
- After staging the updated plugin again, ran `goldberryReplayBuild
  --build-id=<first-id>` in plain and rich modes, with `--info` and
  with `--quiet`. Plain replay matched all 40 event messages in order.
  Rich replay reused the configuration, nested the smoke step and listed
  three distinct outputs. It hid successful tool exits until `--info`.
  Checked status colors with `NO_COLOR` unset. Quiet replay was silent.
  Neither saved log contained terminal escapes. Replayed the same ID
  with the locally installed Gradle 9.2.0 and confirmed ASCII symbols.
- Repeated the plugin checks in a separate output directory after the
  final queue and installer cancellation changes. With the optional
  GraalVM rebuild omitted, 209 tests passed and three skipped. Covered
  a cancelled queue with a verified result, a missing tool, wrapped
  interruption and a terminated signing process. Repackaged the same
  counter with `goldberryPackageTargets -x nativeCompile --console=rich`.
  All six zero exits stayed in the event file. The summary listed the
  built and collected DEBs once each. The checksum and extracted counter
  smoke check passed again.
- Ran `:build-logic:test --rerun checkMarkdown --continue`. All 459 tests
  passed and Markdown checks passed. The [module-path launch](#build-and-test-selection)
  with the local Linux x64 library, Media and Vector directories and SDL's
  dummy driver painted three Showcase frames on the CPU.
- Live hosted transfers and cancellation, signed platform packages,
  application test reporting and both IDE clients remain open.
  [Acceptance](#native-distribution-acceptance)

### Native distribution acceptance

The [distribution plan](gradle-plugin-plan.md#native-distributions) and
[build reporting contract](gradle-plugin-plan.md#build-progress-and-logs)
are under development. Use the standalone counter in both Gradle DSLs and a second
fixture with optional libraries. Keep the [existing plugin checks](#gradle-application-and-ide-plugin-acceptance).

1. **Release inputs.** Use Gradle TestKit with a local release fixture.
   Check target and module selection, cold and cached downloads, offline
   builds, local snapshots and invalid checksums, ABIs and archive paths.
   Build outside the checkout with GraalVM 25 and the host linker, without
   the superbuild sources. Confirm JVM and tracing tasks keep working.
2. **Linkage and resources.** Exercise each linkage with embedded, external
   and hybrid assets. Inspect dependencies and image resources for duplicates.
   Move the directory, change the working directory and run static and
   dynamic builds with an unusable temp directory. Check FFM calls, ABI
   layouts, optional modules and missing WebView runtimes. Verify nested CSS
   imports, images, fonts, KDL, localization and module isolation. Replace
   external CSS without relinking, then test missing and escaping paths.
   Compare executable, installed and compressed sizes for identical inputs.
3. **Packages.** On clean target systems install, launch, upgrade and remove
   each advertised format. Verify desktop metadata, permissions, retained
   user data, signatures, timestamps and applicable notarization tickets.
   Exercise missing credentials and tampered artifacts. Test signed macOS
   rendering on Apple Silicon. Verify hosted collection of multi-file
   outputs, failed targets and cancellation without stale results.
4. **Reporting.** Use synthetic tool output and a fake clock to compare
   step IDs, parentage, ordering and outcomes across rich and plain Gradle
   runs, file replay and [both IDEs](ide-plugin-plan.md#native-packaging-and-live-build-progress).
   Include concurrent targets, unknown totals, cache hits, skips, subprocess
   failures, cancellation and an IDE disconnect. Assert one terminal state
   per step, actionable diagnostics and links to this run's verified outputs.
   Inject fake credentials in arguments, URLs, split streams and exceptions.
   Check every destination for leaks and plain logs for terminal escapes.

**Native build reporting, 2026-12-14.** Working tree based on
`02ecd2ff`, Linux x64, Temurin 25.0.5.1, Gradle 9.9.3 and GraalVM CE
25.4.4.1.1. [Progress](gradle-plugin-progress.md) ·
[Event format and replay](snapshot/goldberry-gradle-plugin.md#read-and-replay-native-build-logs)

- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:javadoc`
  offline with `-Pgoldberry.skipNative=true`, a private cache, five
  [rehearsal inputs](#december-13-ci-and-release-rehearsal) and both
  consumer repository properties pointing at a temporary local Maven
  repository. The first full run found that a separately registered
  archive resolver had no application reporting service. Restored
  its standalone log and repeated the suite. 194 cases passed. The
  native Windows MSI and macOS DMG checks and the optional embedded
  rebuild and tracing case were skipped.
- TestKit exercised the Gradle configuration cache, task output cache,
  up-to-date compilation, skipped distribution and failed signing.
  Checked split output, control sequences, credential-bearing arguments,
  interrupted tools, concurrent event ordering and malformed replay input.
  Simulated host signing tools and used a local HTTP server for runner
  cancellation, transfer and partial success. The runner tests sent
  no requests to GitHub.
- Staged the plugin and toolkit with `publishToMavenLocal` in a
  temporary repository. Ran the standalone Groovy counter with dynamic
  linkage and external resources via `goldberryPackageTargets --offline
  --configuration-cache --build-cache --console=plain`, using
  `-Pgoldberry.version=2026.4-SNAPSHOT`, `-Pgoldberry.repository=<repo>`
  and `-Pgoldberry.nativeArchives=<zip-directory>`. Checked the collected
  DEB with `sha256sum --check` and ran the collected executable from
  `/` with `TMPDIR=/dev/null -Djava.io.tmpdir=/dev/null` and `--smoke`.
- The first counter rehearsal recorded 31 events for ten steps.
  Repeated with `--console=rich` and saw configuration cache reuse,
  a new ID, seven up-to-date steps and three successful steps.
  Every step had a single terminal event. The plain text logs had no
  terminal escapes. Gradle grouped two overlapping tasks differently on
  the console. The messages and order within each step matched.
  `goldberryReplayBuild --build-id=<UUID> --console=plain` reproduced the
  31 messages in sequence and ran only the replay task.
- Rebuilt the counter with structured phase counts and toolchain
  reporting. Checked all eight phases, JDK version, zero exit code
  and the build-relative paths and sizes of the executable, built DEB,
  verified DEB and collected installer. Replayed all 32 events in order,
  verified the checksum and repeated the smoke test. The host reported the same loader diversion
  warning as in the Debian rehearsal.
- Ran `nativeDistribution --parallel -x nativeCompile` in two application
  subprojects with pre-staged executables. Each stream contained only
  its project's task. Added the project path to the summary so the
  two build IDs can be distinguished.
- `:build-logic:test --rerun` passed 457 cases and
  `:native:libgoldberry:checkPinnedRefs` passed. The
  [module-path launch](#build-and-test-selection) painted three CPU
  frames. `checkMarkdown` reported unrelated formatting in
  `docs/goldberry-performance-experimental-plan.md` and
  `docs/goldberry-kotlin-support-implementation-plan.md`.
- Open checks include live hosted cancellation, signing on the target
  machines and consumption, disconnection and replay in both IDEs.

**Windows and macOS installers, 2026-12-14.** Working tree based on
`b5606cf5`, Linux x64, Temurin 25.0.5.1, Gradle 9.9.3 and GraalVM CE
25.4.4.1.1. [Progress](gradle-plugin-progress.md) ·
[Installer settings](snapshot/goldberry-gradle-plugin.md#configure-native-installers)

- Ran `./gradlew --offline -Pgoldberry.skipNative=true` with a private
  cache and local Linux x64 libraries. Ran `:common:test`,
  `:native:libgoldberry:test` with `*NativeDirectoryTest` and
  `*ExportedSurfaceTest`, `:core:test --tests '*ApplicationResourcesTest'`,
  `:optional:media:test --tests '*MediaNatives*'`,
  `:optional:vector:test --tests '*VectorNatives*'` and
  `:widgets:test --tests '*BoundaryTest'`. All 70 tests passed. The
  five changed runtime modules passed Spotless and Javadoc.
- Used the [local rehearsal](#december-13-ci-and-release-rehearsal)
  repository and archive inputs. Ran `publishToMavenLocal` for the
  plugin and changed runtime modules in a temporary Maven repository.
  The Gradle plugin compiles with JDK 25 and targets the Java 17 daemon
  baseline. The focused `:native:gradle-plugin:validatePlugins` and
  `:native:gradle-plugin:test` checks covered host selection, foreign
  task rejection, both Gradle DSLs, upgrade identity, WiX XML, bundle
  paths, modified files and rejected signing inputs. TestKit caught
  a missing lifecycle dependency before the successful rerun.
- Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc` with both consumer repositories pointing
  at the local rehearsal and `-Pgoldberry.consumer.offline=true`. 179
  cases passed. The MSI and DMG tool tests require their respective
  operating systems. The opt-in embedded rebuild and tracing test was
  skipped. The standalone counter below used dynamic linkage.
- Ran `goldberryPackageTargets --offline --configuration-cache` in
  a separate Kotlin counter with `-Pgoldberry.version=2026.4-SNAPSHOT`,
  `-Pgoldberry.repository=<repo>`, `-Pgoldberry.nativeArchives=<zip-directory>`
  and external resources. Verified the Linux x64 DEB with `sha256sum
  --check`, `dpkg-deb --extract` and `desktop-file-validate`. Its private
  tree matched the collected distribution. Both counters passed
  `--smoke` from `/` with extraction disabled. The host reported the
  same loader diversion warning as in the DEB rehearsal below.
- Moved the Linux executable under `Relocated Counter.app/Contents/MacOS`,
  its shared libraries to `Contents/Frameworks` and the resource tree to
  `Contents/Resources/resources`. The counter passed again. Removing
  CSS or the core library produced a diagnostic with the correct bundle
  path. This exercised the path logic with Linux binaries.
- All 457 `:build-logic:test --rerun` cases and
  `:native:libgoldberry:checkPinnedRefs` passed. The
  [module-path launch](#build-and-test-selection) painted three CPU
  frames. The only `checkMarkdown` failure remains the pre-existing
  trailing spaces in `docs/goldberry-performance-experimental-plan.md`.
- Ran the counter workflow's Python selection and packaging steps
  against synthetic executables and installers. Checked both modes
  for all four classifiers. No GitHub workflow was dispatched.
- **Open on the target runners.** Run `:native:gradle-plugin:test --tests
  '*WindowsInstallerTest'` on Windows x64 with WiX 4.0.6 on `PATH`, and
  `--tests '*MacInstallerTest'` on macOS AArch64 with `hdiutil`. Check the
  [counter](../native/gradle-plugin/src/test/fixtures/counter/README.md#native-distributions-and-packages)
  with `nativeVerify`, then install, upgrade and remove the app. Exercise
  Authenticode timestamps, signed app launch with Hardened Runtime,
  Apple Silicon rendering, camera and microphone prompts, notarization
  and Gatekeeper with protected credentials. Verify live cross-host
  collection and partial failures. The Linux checks do not exercise the
  native Windows or Apple tools.

**Staging and Debian packages, 2026-12-14.** Linux x64, Temurin 25.0.5.1,
Gradle 9.9.3 and GraalVM CE 25.4.4.1.1, working tree based on `b5606cf5`.
[Progress](gradle-plugin-progress.md) ·
[Counter](../native/gradle-plugin/src/test/fixtures/counter/README.md#native-distributions-and-packages) ·
[Package settings](snapshot/goldberry-gradle-plugin.md#build-a-debian-package)

- Ran `:native:gradle-plugin:publishToMavenLocal` with a temporary
  `-Dmaven.repo.local`, the five [rehearsal inputs](#december-13-ci-and-release-rehearsal),
  `--offline -Pgoldberry.skipNative=true` and a private Gradle cache.
  Reused the rehearsal's local toolkit and Linux x64 native ZIPs.
  Ran `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc` with `goldberry.consumer.repository`
  and `goldberry.consumer.portableRepository` pointing at the temporary
  repository, `goldberry.consumer.offline=true` and a read-only dependency
  cache. TestKit covered both DSLs, cache reuse, stale files, missing
  signing settings and tampering. 159 plugin tests passed. The separate
  embedded rebuild and tracing test was skipped because the run omitted
  `goldberry.consumer.graalvmHome`.
- Outside the checkout, ran `nativeVerify --offline --configuration-cache`
  with `-Pgoldberry.version=2026.4-SNAPSHOT`, `-Pgoldberry.repository=<repo>`,
  `-Pgoldberry.nativeArchives=<zip-directory>` and `GRAALVM_HOME`.
  Used Groovy with dynamic linkage and external resources, Kotlin with
  static linkage and hybrid CSS. With `-Ob`, the dynamic executable,
  staged files and DEB measured 39,061,760, 52,546,408 and 20,230,014 bytes.
  The static equivalents measured 50,858,472, 50,986,418 and 19,909,348
  bytes. These builds differ in resource placement and version.
  Changing the Groovy counter version and external CSS reused
  `nativeCompile` and retained the executable SHA-256.
- Inspected the ELF versions with `readelf -V`. Both packages needed
  newer system libraries than the toolkit's baseline. Repackaged the
  same binaries with `-x nativeCompile` and `dpkg-shlibdeps`. It warned
  about the host's dynamic loader diversion. Compared the emitted
  `Depends` with the host using `dpkg-checkbuilddeps`. Both require
  glibc 2.43 here. Checked the detached signature using `gpg --verify`
  after `goldberryPackageTargets` with a disposable Ed25519 keyring.
  Tests reject wrong keys, edited bytes, invalid signatures, links,
  escaping paths and altered executable modes.
- Verified `sha256sum --check`, `dpkg-deb --extract` to paths with spaces
  and `desktop-file-validate`. Both extracted counters and the collected
  dynamic distribution passed `--smoke` from `/` with `TMPDIR=/dev/null`
  and `-Djava.io.tmpdir=/dev/null`.
- Used `fakeroot dpkg --root=<temporary-root> --log=<temporary-log>`
  after an unprivileged install failed to set ownership. The first
  rehearsal bypassed dependency checks. Repeated the final install with
  checks enabled and the four dependencies' installed package records
  copied from the host. Installed 1.2.0 static, upgraded to 1.2.1 dynamic,
  ran each and compared the installed tree with the staged files using
  `diff -qr`. Removal cleared the app and desktop entry and retained a
  test preference outside the installation.
- Exercised the counter workflow's Python steps locally with synthetic
  inputs. No hosted dispatch or public upload. Clean target systems,
  Linux AArch64 execution, production signing and live multi-target
  collection remain open.
- `:build-logic:test --rerun` passed all 457 cases.
  `:native:libgoldberry:checkPinnedRefs` and `git diff --check` passed.
  `:example:run -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy`
  with the local Linux x64 libraries painted three CPU frames on the module path.
  `checkMarkdown` reported only the existing trailing spaces on lines
  3, 4, 6, 1305 and 1306 in `docs/goldberry-performance-experimental-plan.md`.
  All changed Markdown files passed the same whitespace and final newline checks.

**Application resource placement, 2026-12-13.** Linux x64, Temurin 25.0.5.1,
Gradle 9.9.3 and GraalVM CE 25.4.4.1.1, working tree based on `1b645898`
including the static host changes below.
[Progress](gradle-plugin-progress.md) ·
[Consumer settings](snapshot/goldberry-gradle-plugin.md#choose-where-application-resources-live)

- Ran `:native:gradle-plugin:test --tests '*NativeResource*' --tests
  '*ResourcePlacement*' --tests '*NativeArchiveResolutionTest'` offline
  with `-Pgoldberry.skipNative=true`. TestKit used a substitute compiler
  in both Gradle DSLs. Switching from hybrid to external and back to
  embedded removed stale files. Changing external bytes reused
  configuration and skipped compilation. Changing embedded markup
  required a new image. Checked classifier resources, module metadata,
  unsafe JAR paths and deterministic filtered JARs.
- Extended the standalone Groovy counter outside the checkout with an
  external stylesheet importing an embedded sheet that imports another
  external sheet. Loaded a relative font, an image by both owner and
  loader, a properties file and embedded KDL. A different module could
  not read the application's external data. Used static linkage and
  `nativeRun --args=--smoke --offline --configuration-cache
  -Pgoldberry.nativeArchives=.` with the plugin's bundled checksums.
  The generated metadata retained only the embedded sheet and KDL.
- Changed the external source background from `#123456` to `#654321`,
  then repeated with `--args="-Dcounter.color=654321 --smoke"` to check
  the painted pixel. Gradle restaged five files. `nativeCompile` and the
  metadata task stayed up to date. `sha256sum --check` confirmed identical
  executable, filtered JAR and path index.
- Copied the executable and `resources/` to a path containing spaces.
  Launched from `/` with `TMPDIR=/dev/null` and `-Djava.io.tmpdir=/dev/null`.
  A direct change to the relocated CSS painted `#abcdef`. An unlisted
  sibling could not replace the embedded KDL. Removing the imported
  stylesheet or replacing it with a symlink outside the resource root
  failed with the module, logical path and resource directory.
- Staged the plugin and toolkit with `publishToMavenLocal` in an isolated
  repository. Used the Kotlin fixture with dynamic linkage and external
  resources. Ran `run --args=--smoke test nativeRun --args=--smoke
  --offline --configuration-cache --build-cache` with the local version,
  repository and archive directory. JVM and native runs passed. Both
  CSS and KDL were absent from the image JAR and generated metadata.
  Moved the executable, libraries and resources together and ran from
  `/` with the temporary directory disabled. After moving aside the
  original resource directory, the same Gradle command restored it
  from cache byte for byte. The executable checksum stayed the same.
- Repeated `:native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc` with the five archive inputs and the
  [isolated consumer repository](releasing.md#rehearsing-locally).
  127 tests passed, including both markers, retained `META-INF` resources,
  a Unix executable named `resources` and refusal to collect a partial
  distribution. The three portable distribution tests and separate
  embedded native rebuild test remained skipped.
- `:core:test` with the application resource, CSS import and URL, font
  and encapsulated resource filters, `:widgets:test --tests '*ImageCacheTest'`
  and `:optional:vector:test --tests '*SvgSourceTest'` passed all 110
  cases with local libraries. After formatting, the three modules'
  `spotlessCheck`, Javadoc, `:build-logic:test --rerun` (457 tests),
  `checkMarkdown` and `:native:libgoldberry:checkPinnedRefs` passed.
  The [module-path launch](#build-and-test-selection) painted three
  Showcase frames with the dummy video driver.

Remaining checks include the full linkage and placement matrix on each
desktop, signed packages and hosted collection of resource directories.

**Static host linkage, 2026-12-13.** Linux x64, Temurin 25.0.5.1,
Gradle 9.9.3, GraalVM CE 25.4.4.1.1 and GCC 15.2, working tree based on
`1b645898`. [Progress](gradle-plugin-progress.md) ·
[Consumer settings](snapshot/goldberry-gradle-plugin.md#link-goldberry-into-the-executable)

- Rebuilt the five Release archives with `GOLDBERRY_STATIC_ARCHIVES=ON`
  and the local source caches. Ran `cmake --build <core-build> --target
  goldberry_static_probe goldberry-webview_static_probe` and
  `cmake --build <module-build>` for Media, Vector and HTML. All five
  probes resolved their tables, rejected a missing name and called their
  ABI functions. A separate combined link checked 579 addresses against
  direct references, including `FLAC__VENDOR_STRING`. A deliberately wrong
  ABI failed a small CMake fixture. No shared library exported a lookup
  function.
- Repeated the [local ZIP rehearsal](releasing.md#rehearsing-locally)
  with these archives. The Linux x64 inputs were real. Other targets
  included fixture files. Ran `./gradlew --offline -Pgoldberry.skipNative=true
  :native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc` with all five artifact directories.
  95 plugin tests passed, including the ZIP matrix, TestKit host archive
  selection, Windows static rejection and build events. The run skipped
  12 conditional consumer tests.
- In separate Groovy builds outside the checkout, ran `nativeRun --args=--smoke
  --offline --configuration-cache -Pgoldberry.nativeArchives=.` with
  `nativeLinkage = "static"`, `-Ob` and the plugin's bundled checksum.
  The [counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)
  painted CSS and invoked its KDL action. Repeating the command reused
  configuration and left `nativeCompile` up to date. Its metadata listed
  only the application CSS and KDL. A second module used test-only
  `--add-exports` to inspect the loaders. It exercised the Media and Vector
  ABIs, the `kYuvI601Constants` data symbol and litehtml layout.
- Copied each executable alone to a path containing spaces. Ran from `/`
  with `TMPDIR=/dev/null` and `-Djava.io.tmpdir=/dev/null`. Both passed.
  Invalid explicit overrides took precedence. `readelf -d` showed no
  Goldberry, GTK or WebKit dependencies. `nm -D` found no Goldberry
  symbols. `strace -f -e trace=file` showed no file creation, Goldberry
  shared library opens or reads of external layout files. The compiler
  events reported 50,858,472 bytes for the counter and 47,385,064 bytes
  for the optional probe.
- Rebuilt the optional probe to check `Webview.isAvailable()` after
  relocation. Placing the shared shim beside the executable left WebView
  disabled. An explicit missing path also returned false. Passing
  `-Dgoldberry.webview.library=<absolute-path>` to the same shim loaded
  it and passed the ABI check. This did not open a browser window.
- Staged the plugin, weaver, BOM, umbrella, Common, natives, core and
  widgets in an isolated Maven repository with `publishToMavenLocal` and
  `-Dmaven.repo.local=<temporary-directory>`. Copied the Kotlin counter
  fixture to a path containing spaces and set `nativeLinkage = "static"`.
  Ran `run --args=--smoke test nativeRun --args=--smoke --offline
  --configuration-cache -Pgoldberry.version=2026.4-SNAPSHOT
  -Pgoldberry.repository=<temporary-directory> -Pgoldberry.nativeArchives=<zip-directory>
  -Pgoldberry.targets=windows-x64`. Both JVM and native launches used
  Linux x64. The relocated Kotlin executable also passed.
- Repeated the plugin checks with the same archive inputs,
  `-Pgoldberry.consumer.repository=<temporary-directory>` and
  `-Pgoldberry.consumer.offline=true`. Supplied a read-only copy of the
  dependency cache via `GRADLE_RO_DEP_CACHE` for the isolated builds.
  108 cases passed, including the Groovy and Kotlin counter launches
  and both plugin markers. Three portable distribution cases and the
  separate embedded native rebuild case were skipped.
- Ran `:common:test` and focused `:native:libgoldberry:test`,
  `:optional:html:test`, `:optional:media:test` and `:optional:vector:test`
  with the local shared libraries and
  `-Dgoldberry.litehtml.probe.library=<libgoldberry_litehtml.so>`.
  All 92 cases passed. After Spotless formatting, the five modules'
  `spotlessCheck`, `:native:libgoldberry:checkPinnedRefs`,
  `:build-logic:test --rerun` (457 tests) and `checkMarkdown` passed.
  The [module-path launch](#build-and-test-selection) painted three
  Showcase frames on the CPU with SDL's dummy driver.

Linux AArch64, macOS AArch64, the hosted archive matrix, the standalone
Showcase image and a live WebView page remain open. Windows static builds
require an MSVC-compatible dependency chain.

**Release production and dynamic linkage, 2026-12-13.** Linux x64,
Temurin 25.0.5.1, Gradle 9.9.3 and GraalVM CE 25.4.4.1.1, working
tree based on `adf780ce`. [Progress](gradle-plugin-progress.md) ·
[Release layout](releasing.md#native-release-archives)

- Set `GOLDBERRY_STATIC_ARCHIVES=ON` for the CMake builds. Built
  `goldberry_static_probe` and `goldberry-webview_static_probe` in
  Release mode with current source pins, disconnected FetchContent
  and `-DGOLDBERRY_REQUIRE_PLATFORM_INTEGRATION=OFF`. The optional
  Media, Vector and HTML builds ran their own probes. Linked all five
  archives in one C++ executable with `-Wl,--require-defined,<symbol>`
  for each export. `nm -g --defined-only` found all 579 symbols and
  `readelf -d` found no Goldberry shared dependency. The executable
  reported SDL 3.4.22, HarfBuzz 15.2.0 and core, WebView, Media,
  Vector and HTML ABIs 30, 9, 3, 1 and 1. This was a host build outside
  the manylinux container.
- The [local rehearsal](releasing.md#rehearsing-locally) used the four
  classifier input directories and `-Pgoldberry.staticArtifactsDir`.
  Run `:native:gradle-plugin:nativeReleaseArchives :native:gradle-plugin:test
  --tests '*NativeReleaseArchivesTest' :native:gradle-plugin:jar` with
  `--offline -Pgoldberry.skipNative=true`. Repeat with
  `-Pgoldberry.release=true -Pgoldberry.releaseTag=v2026.4` for local
  version selection only. Seven ZIPs passed resolution through the bundled
  checksums. Linux x64 used locally built libraries. Other platforms used
  fixtures for missing inputs and require their own runners.
- Compared the numbered JAR's checksum file to the staged manifest.
  Parsed all seven changed workflows and exercised the attachment script
  with a local substitute for `gh`. A draft accepted the seven ZIPs and
  manifest. A non-draft and a changed ZIP both stopped before upload.
  `checkLicenses -Pgoldberry.releaseCheck=true` passed for 29 components.
  No tag, signing, external upload or deployment was performed.
- Built the modular counter from the fixture's main sources against local
  toolkit JARs. Used `nativeLinkage = "dynamic"`, GraalVM 25, `-Ob`, a
  local Linux x64 ZIP and the plugin's bundled SHA-256. Ran
  `nativeRun --args=--smoke --offline --configuration-cache`. The counter
  also passed after copying the directory to a path containing spaces
  and launching from `/` with `-Djava.io.tmpdir=/dev/null`. Removing the
  companion directory and setting a missing explicit override each
  reported the expected library path. Generated metadata contained only
  the counter's KDL and CSS. The relocated application also passed
  with the fresh numbered rehearsal ZIP's Linux x64 libraries.
- The module-path launch `:example:run -Pgoldberry.example.frames=3
  -Dgoldberry.backend.videoDriver=dummy -Pgoldberry.skipNative=true`
  painted three CPU frames with the local platform libraries. The Common
  installation-path and core, WebView, Media, Vector and HTML loader
  tests passed. The existing Media install had dav1d 1.5.4. Rebuilding
  with the pinned 1.5.5 and supplying `-Pgoldberry.media.libdir` fixed
  the version assertion.
- Ran `./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test
  --rerun :native:gradle-plugin:test --rerun :native:gradle-plugin:check
  :native:gradle-plugin:javadoc :native:libgoldberry:checkPinnedRefs checkMarkdown`.
  All 457 build-logic tests and 90 default plugin tests passed. The
  default run skipped 13 conditional cases. Repeated the isolated
  publication rehearsal below with the five archive input directories
  and `--tests '*NativeReleaseArchivesTest'`. All ten selected tests
  passed, including the archive matrix and both plugin markers. The
  full published toolkit and portable distribution cases remain open.
  Spotless passed for Common, native bindings, HTML, Media and Vector
  after formatting the new loader code. Local checks resolved 59
  documentation links and `git diff --check` passed.

The hosted rehearsal, public release and relocated non-Linux executables
remain open. Windows static output requires an MSVC-compatible dependency
chain. The static archive checks exercise a native linker and ABI calls.
The static host check above covers Native Image on Linux x64.

**Release downloads and offline resolution, 2026-12-13.** Linux x64,
Temurin 25.0.5.1 and Gradle 9.9.3, working tree based on `adf780ce`.
[Progress](gradle-plugin-progress.md) ·
[Release command](snapshot/goldberry-gradle-plugin.md#resolve-a-release-archive)

The plugin check and Javadoc commands below passed with 89 tests run.
The default run skipped 12 publication and consumer cases. The isolated
rehearsal below then passed all nine selected marker and compatibility
tests. A loopback HTTP server checked the numbered asset request, redirects, signed
URL redaction, truncated bodies, cancellation, digest mismatch, cache
reuse and repair. Missing or duplicate pins made no request. Cancellation
exposed a late HTTP subscription that could recreate a deleted temporary
file. The downloader now opens only a caller-created file and the
interruption test passed. TestKit exercised an offline miss and staged a
ZIP from a private Gradle user home with `--no-build-cache` and
`--configuration-cache`. No external release service was required.

The public tag check still requires real ZIPs and authenticated checksums.
With a clean Gradle user home, run the release command for each target
and mode. Move the staged files aside, disable Gradle's task output cache
and repeat offline. Compare the extracted trees and verify that a changed
pin cannot select the old ZIP. Qualify the libraries on each target.

**Local archive rehearsal, 2026-12-13.** Linux x64, Temurin 25.0.5.1,
Gradle 9.9.3, working tree based on `adf780ce`.
[Progress and ZIP format](gradle-plugin-progress.md#local-zip-format) ·
[Task](snapshot/goldberry-gradle-plugin.md#verify-a-local-native-archive)

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:check :native:gradle-plugin:javadoc
./gradlew --offline -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown
git diff --check
```

The plugin checks and Javadoc passed with 81 tests run and 12 publication
and consumer cases skipped in the default run. All 455 build-logic tests
passed without skips. Markdown and whitespace checks passed.
TestKit ran offline Groovy
and Kotlin consumers with a local Maven fixture. Both reused configuration,
reported up-to-date results, selected transitive Media and respected the
explicit HTML classifier. Changing the trusted digest failed verification.
Unit cases cover synthetic Windows static files, invalid paths, missing
files, ABI and identity mismatches, log ordering and failure isolation.

An isolated offline rehearsal ran nine additional tests with no skips.
At that revision, both markers resolved and wove libraries from Groovy
and Kotlin. The legacy launch, off-host task selection and dirty checkout
checks passed. The commands below use the [current marker checks](#single-gradle-plugin-marker).
The full counter and portable distribution suites need the
[toolkit repository and classifiers](releasing.md#rehearsing-locally).

```sh
repo=$(mktemp -d)
./gradlew --offline -Pgoldberry.skipNative=true -Dmaven.repo.local="$repo" \
    :native:gradle-plugin:publishToMavenLocal :native:weaver:publishToMavenLocal
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:test \
    -Pgoldberry.consumer.repository="$repo" -Pgoldberry.consumer.offline=true \
    --tests '*PublishedPluginArtifactsTest' --tests '*applicationPluginWeavesLibraries' \
    --tests '*standaloneWeavePluginIsUnavailable' \
    --tests '*offHostTargetOverrideDoesNotScheduleLocalCompilation' \
    --tests '*mixedDirtyBuildFailsPreflightAndClearsOnlySelectedResults'
```

In a separate consumer, assemble the [local ZIP](gradle-plugin-progress.md#local-zip-format)
from the Linux x64 core, WebView, Media, Vector and HTML classifier files.
Run `goldberryResolveNativeLibraries` with `--offline --configuration-cache --build-cache`,
move the output aside and repeat. All 15 files matched the source ZIP
byte for byte on both the initial run and the Gradle build-cache hit.
This exercised local staging only. Native linking, platform qualification
and IDE reporting remain open.

**Exploratory evidence, Linux x64.** A temporary GraalVM 25 probe resolved
550 core, media and vector symbols and called five functions. Its static
executable was 27.94 MiB. The adjacent build was 12.69 MiB executable and
28.10 MiB installed. The embedded build was 30.25 MiB. A separate
`dpkg-deb` probe read external assets after relocation. With a disposable
test key, `gpgv` accepted the detached signature and rejected changed bytes.
These were isolated probes. Production qualification remains open.

**Plan check, 2026-12-13.** On Linux x64 with JDK 25, the documentation
changes against `adf780ce` passed `git diff --check -- docs` and
`./gradlew --offline :build-logic:test --rerun checkMarkdown -Pgoldberry.skipNative=true`.
All 455 build-logic tests passed with no skips. A separate check resolved
all 27 new local links and anchors. The application and native suites were
outside this documentation-only change.

### Browser target acceptance

Review the [browser plan](web-target.md#5-decisions-for-the-owner) with the
owner before the spike. Refresh the compiler and browser compatibility
evidence before choosing an implementation.

| Phase | Check |
|---|---|
| 0. Compiler and rendering spike | Compile `:common` and the pure-Java slice of `:core` (CSS, KDL, widget and element trees, layout model) through TeaVM 0.16 Wasm GC and through Web Image if an Oracle GraalVM 25.1+ build is available. Record refusals including missing classes, bootstraps, reflection and `ServiceLoader`. Build Blend2D with `BLEND2D_NO_JIT`, HarfBuzz and Yoga with Emscripten. Render a button with text and a shadow in a C test and compare with the desktop golden under RASTER tolerance. Show pixels in the browser after the compiled Java code calls the module and reads the Blend2D buffer through a `ByteBuffer`. Measure the compiled toolkit, Wasm C libraries and fonts. Record the results before choosing the compiler and drawing path. |
| 1. Core compilation | `:core` and `:widgets` compile for the browser target in CI. |
| 2. Native bindings | The core text and paint tests that need no window pass in a headless browser. |
| 3. Browser backend | Run the counter in Chromium and Firefox. Check text input, scripted IME composition, resizing and HiDPI. |
| 4. Showcase | Capture the browser-supported screens in headless Chromium with Playwright and compare with desktop goldens under RASTER tolerance. Exercise Firefox manually initially. |
| 5. Packaging and CI | Run the browser CI lane on each push and stage the guide section. |

## Document views and UI sound checks

### Large Markdown previews

Before adopting incremental parsing, measure parsing separately from
styling and layout on the same large note. Compare sectioned, continuous
and full views. Check selection and keyboard access to distant tasks and
links. [Document views](snapshot/components/content.md)

### Engine-backed HTML

Check the optional HTML classifier in a Native Image on each supported
target. Verify the fallback when the classifier is absent. For rendering
changes, use the [probe procedure](../tooling/tools/litehtml-probe/README.md#retained-probe-limits)
and the [HTML resource contract](content-widgets.md#engine-backed-html).

### UI sound device checks

On a physical audio device, play repeated cues over audible Media
playback while keeping microphone capture active. Check device ownership
and confirm that shutdown releases all references.

## GPU

| Area | Verification |
|------|--------------|
| HDR output | On an HDR display, exercise a supported HDR10 or extended-linear swapchain. Keep toolkit UI at SDR reference white and verify that the scene can draw above it. Media tone-maps HDR for SDR. [Colour decision](../book/src/adr/0659-hdr-and-wide-gamut-video-is-tone-mapped-to-sdr.md) |
| Windows hardware ray tracing | Run `HardwareRayTracerTest` with `goldberry.raytracing.required`, `:optional:gpu:rayTraceProbe` and the ray-traced Showcase room on a Windows machine with a Vulkan ray-tracing GPU. [Ray-tracing guide](../book/src/components/gpu.md#ray-tracing) |
| macOS hardware ray tracing | Check which ray-tracing capabilities a real Metal device and MoltenVK expose. Use the existing lighting reference for any candidate tier. [Vulkan tier decision](../book/src/adr/0666-rays-are-traced-on-a-vulkan-device-of-the-toolkits-own.md) |
| In-place composition (T-30) | Run a composited window on Metal and Direct3D 12. Record the selected upload path and exercise repeated damaged frames and fallback. Measure memory and transfer costs with the upload benchmark and runtime device probe. [In-place composition](../book/src/components/gpu.md#a-composited-window-paints-in-place-too) |
| Desktop recovery | Move composited windows between displays with different scales and refresh rates. Test recovery from a GPU switch or device loss and check the CPU fallback. [Presentation decision](../book/src/adr/0480-windows-present-through-the-gpu-by-default-and-on-the-cpu-where-it-cannot.md) |
| Showcase and Media presentation | Run `:example:gpuTest` for the Showcase room and `:optional:media:gpuTest` for video parity on the target driver when changing presentation. Linux and macOS workflows run native and optional GPU tasks. [Media GPU parity](#media-gpu-parity-on-linux) |

## Media

### Media libraries and playback

- With JDK 25, run `:optional:media:check -Pgoldberry.skipNative=true` with
  `-Pgoldberry.media.libdir=<dir> -Pgoldberry.media.required=true` to require
  an existing Media library and layout file. Add
  `-Pgoldberry.platform.required=true` to require the host system-decoder lane.
  Use the superbuild's install directory for tests against a local build.
  The four-target Media lane runs codec, module and packaging checks. The
  bundled library and each classifier have separate layout and loading checks.
  [Media workflow](../.github/workflows/media.yml)
- Check exports after linking with `check_exports.cmake`, using
  `exports/goldberry-media.symbols`. Compare the generated
  `media-layout.properties` with Java layouts and the Linux x64 fixture.
  The target is 5 MB stripped and the build fails above 6 MB.
- Check virtual-clock playback, fallback between providers, and seeks against
  the fixture corpus. Use `VirtualSink` for audio timing and a manually
  advanced `MediaClock` otherwise. For CPU presentation, advance to fixed
  timestamps and compare byte-exact `BLImage` output. The software AV1 and VP9
  fixtures use FFmpeg's `framemd5` as reference. [Media scenarios](goldberry-media.md#7-key-scenarios)
- Check the Cisco OpenH264 binary's distribution terms and codec profile
  coverage before adding the proposed provider.
- On the target GPU driver, run `:optional:media:gpuTest` for CPU/GPU pixel
  parity. The SDR comparisons use `YuvConverterTest` and `VideoOnGpuTest`
  against one Java reference. The per-channel tolerance is 2 levels for 8-bit
  and 3 levels for 10-bit, where the libyuv path truncates its last shift.
  Tone-mapped CPU present is within one level of the reference. GPU present
  is within six levels of CPU present on the tone-mapped fixture.
  [Media GPU parity](#media-gpu-parity-on-linux)

### Vulkan AV1 hardware decoding

This check is open on an AV1-capable Vulkan Video device. Use a driver with
an AV1 decode queue that supports both 8- and 10-bit Main 4:2:0 and set
`JAVA_HOME` to JDK 25. On Linux, select the target driver using
`VK_DRIVER_FILES` when multiple Vulkan implementations are installed.

```sh
./gradlew :optional:media:test --rerun \
    --tests 'dev.goldberry.media.platform.vulkan.VulkanVideoDecodeTest.bitExact' \
    -Pgoldberry.skipNative=true
```

Check the two 256×144 AV1 rows in
`optional/media/build/reports/tests/test/index.html`. The 8-bit
`clip-av1-256.mkv` row uses NV12 and the 10-bit `clip-av1-256-10bit.mkv` row
uses P010. Both must execute and pass the frame count, timestamp and exact
decoded checksum assertions. A skipped row leaves the hardware check open.

[Hardware test](../optional/media/src/test/java/dev/goldberry/media/platform/vulkan/VulkanVideoDecodeTest.java) ·
[Vulkan Video decision](../book/src/adr/0663-vulkan-video-decodes-on-the-gpu-with-the-headers-read-in-java.md)

## Downstream desktop verification

| Request | Check |
|---------|-------|
| T-05 | On Linux X11 and Wayland, Windows and macOS, use the Showcase Capture screen with a USB camera and headset microphone. Unplug and replug both, select a device and mode, and record and play a clip. Check the macOS permission prompt and Linux's PipeWire selection. In a packaged Flatpak, confirm that portal permission grants access to the PipeWire remote and delivers frames. Confirm that denial leaves capture unavailable and the Showcase responsive. The pinned SDL has the D-Bus portal path. [Camera guide](../book/src/components/camera.md) · [PipeWire notes](upstream/sdl-pipewire-camera-buffers.md) |
| T-08, T-32 | Test the JavaScript bridge, user agent on the initial request, cookie deletion and jar clearing on WKWebView and WebView2. [Web view sign-in](../book/src/components/content.md#signing-in-through-a-page) |
| T-09, T-10 | Check keychain store, lookup and delete on macOS and Windows. Deliver a registered URL from macOS to the running app and verify its single-instance handoff. [Tessera handoff](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/gaps/answers-tessera.md) |
| T-16 | Resize a GPU video tile during a layout transition. Confirm the layer tracks the animated box. [GPU window model](../book/src/components/gpu.md#what-the-module-does-to-a-window) |
| T-19, T-29 | Check notification activation and badge reset on Windows. Verify an unfocused global shortcut's press and release on Windows and macOS. [Global shortcuts](../book/src/guide/input.md#global-shortcuts) |
| T-20 | Exercise outgoing and incoming native drops. [Drag-out procedure](#native-drag-out-checks) |
| T-25 | Exercise native spelling on Windows and macOS. [Spelling procedure](#native-spelling-checks) |
| T-30 | Exercise in-place composition on Metal and Direct3D 12. [GPU checks](#gpu) |

### Showcase card navigation

Reproduced [#9](https://github.com/DigitalSmile/goldberry/issues/9) on
2026-12-17 with JDK 25 and the Linux x64 renderer on a branch from
`793e6093`. Three checks exposed separate causes.

- The offscreen click on `#jump-design-scrollbars` hit the full-window
  `spotlight`. Its transparent background still received input.
  `pointer-events: none` lets clicks reach both the chips and the card.
- At 125% under Xvfb, SDL placed a tooltip at (80, 20) instead of
  (100, 25). [ADR-0814](snapshot/adr/0814-pointer-positions-use-the-frame-coordinate-system.md)
  describes the conversion in both directions.
- The [cached layer](../book/src/adr/0071-a-layer-is-a-subtrees-raster.md)
  still held the old thumb when the second fade began. Invalidate changed
  content during layout even on frames that skip the layer. Pixel tests
  cover both a moving thumb and a rounded clip outside the damaged area.

Use `-Pgoldberry.skipNative=true` and `-Dgoldberry.native.library=<libgoldberry.so>`.
Under Xvfb, `./gradlew --offline :core:test :core:spotlessCheck :core:pmdMain
:build-logic:test checkMarkdown` passed with 6,411 core tests, three
popup skips and 496 build-logic tests. `:core:javadoc` passed. Set `library`
to the absolute path to `libgoldberry.so` for the three skipped tests,
which passed at each scale.

```sh
for scale in 1 1.25 1.5; do
    SDL_VIDEO_DRIVER=x11 SDL_VIDEO_X11_SCALING_FACTOR=$scale \
        xvfb-run -a -s "-screen 0 2560x1280x24" ./gradlew --offline \
        -Pgoldberry.skipNative=true -Dgoldberry.native.library="$library" \
        :core:test --tests '*.Sdl3PopupTest.real*' \
        --tests '*.Sdl3PopupTest.popupIsSeeThroughOnX11' --rerun
done
```

Forcing X11 at 125% across the SDL tests caused nine failures in tests that
require the dummy driver or 100% scaling. All nine passed under their
normal settings.

`./gradlew --offline :example:installDist :example:spotlessCheck :example:test
--tests '*.ui.shell.*' --tests '*.ui.search.*' --tests '*ShowcaseNavigationTest'
--tests '*ShowcaseShellTest'` passed all 75 cases. An initial concurrent
build replaced the core jar during compilation. The run with the completed
jar passed.

Replayed the three clicks with `xdotool` on the installed Showcase at
1920 × 976 with X11 at 125%, SDL 3.4.18 and `-Dgoldberry.gpu=off`.
Each jump took one click. The tooltip centred above its chip and flipped
below it when the window touched the top of the display. The recorded
thumb faded in place after each jump.

With `-Dgoldberry.native.library=/nonexistent/libgoldberry.so`, rerun
`:core:test` with `--tests` for `dev.goldberry.paint.LayerTest*`,
`dev.goldberry.paint.tree.RoundedClipTest`, `*PopupLifecycleTest` and
`*FrameCoordinatesTest`. All 11 coordinate cases passed and 40
renderer-dependent cases skipped. The three `*CardSpotlightTest` cases
in `:example:test` also skipped without a renderer.

Open on Windows 11 with Direct3D 12 at 125%. In **Design system**, click
**Accessibility baseline**, **Scroll bars** and **Keyboard conventions**
once each while the preceding highlight is visible. Hover a chip and
check that its tooltip stays aligned with it. Watch the thumb stay at the new
position until it disappears.

#### Tooltip wrapping and live DPI changes

On `90bdd16b`, the four-word test label painted three lines in a popup
measured for two. A long identifier needed 870 logical pixels in a
294-pixel content area. Measuring the height at the final width and
allowing breaks inside long words fixed both. On the installed Showcase
at 125% under Xvfb, **States** showed all seven lines. **Scroll bars**
and **Accessibility baseline** also fit.

With the same JDK 25 and Linux x64 renderer, `:core:test` passed 6,414
cases. The three skipped popup cases passed separately at 125% using
the command above. `:widgets:test --tests '*Tooltip*'` passed all 12
cases, including the existing goldens. The headless tests cover a scale
change with a fixed backing size and an open tooltip. Spotless passed in
all three modules, as did `:core:pmdMain`, `:core:javadoc` and
`:example:installDist`. With the missing library path above, the 27
cases in `WindowDamageTest`, `TooltipTest` and `TooltipGoldenTest`
skipped as expected.

`:native:libgoldberry:test --tests '*SdlPatchTest'` passed four checks.
The Linux camera source check skipped in the isolated worktree.
Applied the Windows patch with `apply_patch.cmake` against SDL 3.4.22 and
cross-compiled `SDL_windowsevents.c` and `SDL_windowsmodes.c` for Windows
x64 with CMake and MinGW-w64 GCC 13. The two objects linked together.

Open on Windows with a rebuilt native library. Change the active monitor
from 100% to 125% to 150% and back while Showcase is running. Check the
layout, pointer targets and the full **States** tooltip at each step.
Repeat with two monitors at different scales.

#### Live cursor scaling

On Linux x64, JDK 25 and SDL 3.4.18, launched Showcase from `c3abc817`
under Xvfb with the Yaru cursor theme. With the pointer stationary, changed
`Xft.dpi` and `Xcursor.size` using `xrdb -merge` and signalled the matching
`Xft/DPI` through `xsettingsd`. Leave `SDL_VIDEO_X11_SCALING_FACTOR` unset.
Read the image and hot spot with `XFixesGetCursorImage` after each change.

| Display scale | 100% | 125% | 150% | 200% | 100% |
|---|---:|---:|---:|---:|---:|
| Requested desktop size | 24 | 30 | 36 | 48 | 24 |
| Previous image width | 24 | 24 | 24 | 24 | 24 |
| Updated image width | 24 | 32 | 32 | 48 | 24 |

The theme supplies discrete sizes. A fixed size of 32 through either
`Xcursor.size` or `XCURSOR_SIZE` stayed at 32. The hand over **Scroll bars**
kept its image and hot spot when its tooltip opened. With the pointer over
the search field, changing to 200% moved the field away from the pointer
and the cursor became an arrow without mouse motion.

Ran `./gradlew --offline -Pgoldberry.skipNative=true
-Dgoldberry.native.library=<libgoldberry.so> :core:test :native:libgoldberry:test
--tests '*XcursorSizeTest' --tests '*ForeignSurfaceTest'` under Xvfb.
6,417 core tests and 14 native tests passed. The three skipped popup
checks passed separately under X11 at 125% with the command above.
Without a renderer, `:core:test --tests '*Sdl3CursorIntegrationTest'
--tests '*Sdl3PopupTest' --tests '*CursorTest'` passed 23 cases and
skipped the 16 that needed a renderer. Spotless, PMD and Javadoc passed
for both modules. The 496 cases in `:build-logic:test` passed, as did
`checkMarkdown` and `checkLicenses`. A physical desktop
check on native Wayland, Windows and macOS remains open.

#### GNOME title bar scaling

On 2026-12-17, Ubuntu 26.04.1, GNOME Shell and Mutter 50.1, GTK 4.22.4,
XWayland 24.1.10, Showcase `5cd7965e`, SDL 3.4.18 and JDK 25. At 200%
after a live change, `xwininfo -tree` showed a separate
`mutter-x11-frames` parent. The client's `_NET_FRAME_EXTENTS` reported
38 pixels at the top. Fresh ordinary and maximized X11 clients both
reported 74. The maximized test client kept its XID while Mutter replaced
its frame.

In a private Xvfb display and D-Bus session, ran the installed
`mutter-x11-frames` with an SDL test window. A test harness supplied the
window manager's frame requests and copied the measured frame extents
back to the client. Changed `Xft.dpi` with `xrdb` and the matching
`Xft/DPI` and `Gdk/WindowScalingFactor` with `xsettingsd`. At 100%, 200%
and 100% again, the native header measured 37, 74 and 37 pixels on the
same client. An earlier run missed the return trip when old extents
outlived the frame. The regression test covers that delay.

Repeated the round trip with the Showcase module at 1920 × 976 using
`SDL_FRAMEBUFFER_ACCELERATION=0` to keep the XID stable on the CPU path.
The harness waited for the client's decoration request before asking
the helper for a new frame. The measured heights were 37, 74 and 37.

With the same renderer flags as above, `:core:test` passed 6,417 cases.
Three popup cases skipped and passed separately at 125% under X11.
`:native:libgoldberry:test` passed 27 cases with `--tests` for
`*MutterFrameTest`, `*ForeignSurfaceTest`, `*XlibVisualsTest` and
`*XcursorSizeTest`. The 496 build-logic tests, `checkMarkdown`,
`checkLicenses`, Spotless, PMD and Javadoc passed.

Open on the full desktop with the updated Showcase. Change the display
scale in Settings and back while maximized, then while restored. Check
that the title bar and its controls match a freshly opened window,
the window keeps its state and the buttons still work.

### Scaled pointer input

Reproduced [#5](https://github.com/DigitalSmile/goldberry/issues/5) on
2026-12-16 with JDK 25, Linux x64, Xvfb, X11 and CPU rendering. The
2026.3 Showcase with SDL 3.4.18 opened Values when clicking Buttons at
125%. At 100% the same control worked. The 2026.4 snapshot with SDL
3.4.22 reproduced all three selections from the recording.

Set `SDL_VIDEO_DRIVER=x11`, `SDL_VIDEO_X11_SCALING_FACTOR=1.25` and
`-Dgoldberry.gpu=off` for the installed Showcase. Use a 2560 × 990
client area and send window-relative clicks with `xdotool`.

| Target | Position in pixels | Before | After |
|---|---|---|---|
| Home → Choices | 875, 568 | Rich input | Choices |
| Sidebar → Buttons | 108, 495 | Values | Buttons |
| Sidebar → Design system | 125, 404 | Buttons | Design system |

All ten clicks passed after the fix. The other checks covered sidebar
Choices at 125% and all three sidebar targets at 100% and 150%.

With `-Pgoldberry.skipNative=true -Dgoldberry.native.library=<libgoldberry.so>`
and the snapshot library, `./gradlew --offline :core:test --rerun
:core:spotlessJavaCheck :core:pmdMain` passed under Xvfb. Of 6,410 tests,
6,407 passed and three required popup support. All three passed separately
with `SDL_VIDEO_DRIVER=x11` and `:core:test --tests '*.Sdl3PopupTest.real*'
--tests '*.Sdl3PopupTest.popupIsSeeThroughOnX11'`.
The 488 tests in `:build-logic:test` passed, as did `checkMarkdown`,
`:core:spotlessCheck`, `:core:pmdMain` and `:core:javadoc`.

Open on Windows 11 with Direct3D 12. Set display scale to 125% before
launch, maximize Showcase and check that hover and click select the same
row. Repeat after moving between displays with different scales.

### Native drag-out checks

On X11, Wayland, Windows and macOS, use the Showcase Input screen to drag a
file to a file manager and an image into an application that requests its
bytes. Repeat in the opposite direction and onto a drop target in Goldberry
from a drag that began in Goldberry. Verify cancellation, the reported
operation and the first click after the drag. After X11 INCR lands, include
an image larger than one server request and a target that declines a drop
in the XDND coverage. After the Wayland target path lands, include an
in-app offer with only a custom MIME type. Check that app-to-app drops,
incoming external drops and clipboard operations still share the same seat
and data device. [Drag-out plan](drag-out.md)

### Native spelling checks

Use JDK 25 and set `GRAALVM_HOME` to a Java 25 GraalVM distribution:

```sh
./gradlew :example:nativeImage
example/build/native/goldberry-showcase-linux-x64 -Dgoldberry.example.screen=forms
```

Use `goldberry-showcase-macos-aarch64` on macOS Arm64 and
`goldberry-showcase-windows-x64.exe` on Windows. Select **Spelling** from
the Forms screen navigation and run these checks on Windows and macOS.

1. Right-click `jorney` in the title and choose **journey**. Undo restores
   `jorney` in one step.
2. Scroll the page, then put the caret in `jorney` and press Shift+F10.
   The menu opens beside the field. Enter accepts **journey**.
3. Open the menu on `recieved` in the note. Enter accepts **received**.
   Reopen after undo, then use Down and Enter to choose **relieved**.
   Verify the surrounding words and the line break after each edit and undo.

## Design and web-view checks

### Widget accessibility and layout

Exercise keyboard focus and operation, semantic names and roles, both
themes, contrast, reduced motion and opaque materials for reduced
transparency. Check layout through 150% text scale, the reserved scroll
gutter, and 32 px targets where the control design calls for them.
[Design baseline](design-system.md#4-accessibility-baseline) ·
[Widget development checks](#widget-development-checks)

### Chart dashboard

On a desktop, exercise Add chart, Edit, Remove, Save and Cancel in
Showcase. Verify focus, keyboard and pointer operation and card layout
in both themes. [Dashboard](snapshot/charts.md#chart-dashboard)

### Comparison and schedule charts

Check the waterfall balance, bullet targets and bands, state lanes and
Gantt progress on a desktop. Compare pointer and keyboard readings in
both themes. Confirm that editing preserves the card ID.
[Chart guide](snapshot/charts.md#waterfall-chart)

### TeX formulas and Markdown

Run the Native Image and hosted desktop versions of the Showcase
Markdown screen. Check inline baselines, matrix layout, selection,
copying TeX and fallback for unsupported commands.
[Guide draft](snapshot/math.md)

### Scientific plot types and viewport

On a physical trackpad and on the remaining desktop platforms, check
the five Showcase plots. Verify pointer-anchored pinch zoom, ordinary
wheel scrolling, keyboard navigation and reset. Check clipping and
marker selection at maximum zoom. Verify the same screen in Native Image.
[Plots guide](snapshot/plots.md)

### Embedded web-view animation

Use the [web pump probe](web-pump-probe.md) to distinguish delayed
timer delivery, stalled rendering and missing animation callbacks.
