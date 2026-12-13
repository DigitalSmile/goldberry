# Verification

Use this file for open checks, acceptance criteria, verification commands
and recorded results. Record the revision, environment, command and
outcome when updating an entry. Include skips and the capability they need.
[Testing](testing.md) covers test design and troubleshooting.

- [Open verification](#open-verification)
- [Build, CI and release](#build-ci-and-release-verification)
- [Feature acceptance](#feature-acceptance)
- [Documents and audio](#document-views-and-ui-sound-checks)
- [GPU](#gpu), [Media](#media) and [Vulkan AV1 hardware decoding](#vulkan-av1-hardware-decoding)
- [Desktop integrations](#downstream-desktop-verification)
- [Design and web-view checks](#design-and-web-view-checks)
- [Recorded results](#recorded-results)

## Open verification

### Hosted follow-up

- **Snapshot and Qodana.** Confirm the next hosted run verifies all four
  HTML and Vector classifiers, including the macOS checks in the build
  jobs. Check the full Qodana gate on the same revision.
  [Runner capacity and inspections](#macos-classifiers-and-hot-reload-inspections) ·
  [Previous dependency failure](#html-classifier-downloads)
- **Nightly.** Confirm the settled document benchmark on the next
  scheduled run. [December 12 CI](#december-12-ci)
- **TeX parser quality gate.** Confirm the next hosted Qodana run with the
  explicit symbol table types. [Finding and local checks](#tex-parser-quality-gate)
- **Snapshot.** On `ecd37421`, check the Java-only Showcase document test,
  the Linux, macOS and Windows Showcase goldens, and the Windows Media and
  sound tests. [Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/47647585753) ·
  [Earlier failures and local results](#snapshot-follow-up)
- **Gradle plugin publication.** Run the publication workflow on the candidate
  revision and verify both markers from Central snapshots and the numbered
  release. [Local rehearsal](#phase-5-plugin-publication-verification)
- **Hosted analysis.** Reconcile the 79 previously recorded local CodeQL
  findings with the hosted branch and continue reviewing by rule.
  [Current scan](https://github.com/DigitalSmile/goldberry/actions/runs/47647585731) ·
  [Earlier comparison](#hosted-analysis-follow-up)
- **December workflows and native updates.** Check artifact handoffs, caches
  and advisories, native and layout jobs on Linux AArch64, macOS and Windows,
  and the PipeWire fallback headers on manylinux. Confirm the changed Nightly
  schedule and Qodana image on their hosted lanes. Check output and decoding
  independently before adopting the candidate libyuv and minimp3 revisions.
  [December dependency update](#december-dependency-update) ·
  [Lucide and Nightly](#lucide-and-nightly)

### Desktop frame pacing

- **M1, 60 fps Text resize.** Profile the draw phase at the matched sizes
  on Linux. Repeat the 60 Hz check on macOS and Windows. The Linux runs
  completed on both XWayland and native Wayland, but median paint exceeded
  the frame budget on both. The Showcase workflow checks completion and
  reports timings.
  [Capture procedure](#compare-showcase-resize-traces) ·
  [Matched measurements](#matched-transitions-at-60-hz)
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

```sh
./gradlew build checkLicenses checkMarkdown -Pgoldberry.skipNative=true
./gradlew test -Pgoldberry.skipNative=true -Pgoldberry.nativeImage=true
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
| Per-platform | [Linux](../.github/workflows/linux.yml), [macOS](../.github/workflows/macos.yml), [Windows](../.github/workflows/windows.yml) | Native build and verification, ABI probes, widget and raster tests. Linux verifies Wayland through Weston and GPU on lavapipe. macOS runs Metal GPU tests, and Windows runs the live tray suite |
| Native optional libraries | [Media](../.github/workflows/media.yml), [Vector](../.github/workflows/vector.yml) and [HTML](../.github/workflows/html.yml) | Build and test classifiers on all four targets. HTML and Vector verify macOS artifacts on their build runners. Media and Vector also run sanitizer lanes. |
| Native Showcase | [Showcase](../.github/workflows/showcase.yml) | Verify embedded libraries, present frames while resizing and package the three desktop executables. Runs on tags or on dispatch |
| Repository analysis | [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml) | Separate static analysis scans |
| Nightly | [Nightly](../.github/workflows/nightly.yml) | PIT mutation testing, SpotBugs reports and benchmarks when relevant inputs change. Dispatch can run the workflow on demand |
| Packaging | [Snapshot](../.github/workflows/snapshot.yml), [Release](../.github/workflows/release.yml), [Publish](../.github/workflows/publish.yml) | Run the library verification matrix and stage or publish the complete artifact set |
| Pages | [Pages](../.github/workflows/pages.yml) | Check site and book scripts, guide links and the assembled deployment |

Start with the failed test's check annotation, then read the job log and
artifacts for the matching lane.

For reflective and woven binding, run separate Gradle invocations. Weaving
rewrites class files in place. The Showcase lane also loads the libraries
and presents 300 frames during a resize in the GraalVM native image.
[CI diagnostics](testing.md#windows-ci-diagnostics)

### Shared Java CI trial

The [removal of the trial](https://github.com/DigitalSmile/goldberry/commit/73c9bf849045643bf1dcf424b3f58ae2ffe6de31)
retired this four-runner workflow. The following results are historical.
The [CI matrix](#ci-matrix) covers the active workflows.

The initial artifact handoff verification on December 12 used JDK 25 and
separate producer and consumer checkouts. `./gradlew -I .github/scripts/shared-java.gradle
trialJavaBundle -Pgoldberry.skipNative=true` produced a 69.3 MiB archive. With
`-PtrialSharedJava` and the build cache disabled, the restored classes passed
the Linux layout, WebView and widget golden checks. The module-path Showcase
painted three frames with the SDL dummy driver. The full reflective
`build checkLicenses checkMarkdown`, woven `test testCodeCoverageReport`,
and `:build-logic:test` passed. `publishToMavenLocal` into an
isolated repository produced 17 ordinary JARs byte-identical to the shared
build. The packaging step passed all 20 SVG checks and compared the embedded
binaries in all 16 classifiers with previously built native artifacts,
including the HTML builds from [Snapshot #120](https://github.com/DigitalSmile/goldberry/actions/runs/48970502633).
Actionlint 1.7.12 passed the workflow.

The four-runner revision was checked locally on JDK 25 over `a972164e`.
`trialJavaBundle :build-logic:test` passed, including a test that makes two
native builds rendezvous and checks that one failing build fails the job.
On a fresh checkout, the restored plugin JAR and shared classes ran all three
optional classifier suites without a Gradle Java compilation task. Actionlint,
ShellCheck and the artifact wait checks passed, including a failed peer
followed by a partial rerun.

The x64 core, Media, Vector and HTML libraries built in manylinux. WebView
built in Ubuntu 22.04 using the pinned sources already fetched by the core
build. ABI, WebView binding, widget goldens, Media decoding and the
three-frame module-path launch passed. The local Maven rehearsal combined
those binaries with archived peer artifacts. The byte comparisons passed
for all 17 Java JARs and all 16 native classifiers.

The native and optional GPU lanes passed on lavapipe. The default sampler
reproduced the three-level Media pixel difference. The trial ran the Media
comparison with the documented reference sampler. One reference run still
failed the staged-frame assertion in `VideoOnGpuTest.stagedPlanes`. The
restored consumer subsequently passed all 19 cases with each of the archived
and freshly built native libraries.
[Media GPU parity](#media-gpu-parity-on-linux)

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

For example, the December 5 master run on `a6d3aaed` passed with 288
findings. Of those, 217 matched the baseline and 71 were new Moderate
findings, including 69 unused declarations and two loop suggestions. That
run used the 2026.1 linter. The development checkout now pins 2026.3.
[Hosted job](https://github.com/DigitalSmile/goldberry/actions/runs/47502560912/job/145619619869)

CodeQL results belong to a specific branch, commit and analysis category.
Compare the same filters and tracked files when reconciling local SARIF with
GitHub alerts. Confirm the CodeQL job completed and Qodana's inspection ran
and passed the gate on the revision under review.
[CodeQL reproduction](testing.md#codeql-and-github-code-scanning) ·
[Qodana reproduction](testing.md#reproduce-a-hosted-run-locally)

### Known failure signatures

- `CamerasTest.frames` failed while counting callbacks in Linux Java coverage.
  Publishing the picture and notifying listeners happen separately. The test
  now waits for each delivered picture through a queue. [Release coverage failure](https://github.com/DigitalSmile/goldberry/actions/runs/46149502873/job/140992834719)
- Earlier timing and test-fixture diagnoses are in the [historical flake ledger](https://github.com/DigitalSmile/goldberry/blob/b029f73278c2e4adb23778c7428e711e79de1ecf/docs/flaky-tests.md).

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
[Desktop resize measurements](#desktop-resize-measurements)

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
[Recorded checks](#local-gpu-and-media-verification)

For a shader change that addresses the default filter, rerun against default
lavapipe sampling and measure its cost on a hardware driver.

## Feature acceptance

### Optional content module acceptance

| Work | Check |
|---|---|
| Interactive diagram | Pan and zoom the Showcase approval flow. Click a node and reach it by keyboard. Both report the same ID. Update the workflow while zoomed in and confirm that selection, the updated label and the rejection loop still identify the right step. |
| Spreadsheet grid | In the configuration matrix, reject a paste across a read-only column and round-trip a range with empty cells through TSV. Instrument cell requests on a large synthetic sheet and confirm that scrolling requests a bounded window on both axes. |
| Maps | Pan and zoom an offline route map. A marker stays aligned with its route, selection reports its ID and a missing tile leaves adjacent tiles usable. |
| Math | Render an inline fraction between two words and a display matrix. Check baseline alignment at two text sizes and a readable fallback for an unsupported command. |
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
| Chart dashboard | Add a chart, change its title and type, and remove it. Cancel an edit and confirm the visible chart stays as it was. Verify the controls with pointer and keyboard input. [Checks and results](#chart-dashboard) |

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

### Gradle application and IDE plugin acceptance

The [goldberry-gradle-plugin plan](gradle-plugin-plan.md) includes local
consumer checks and publication. On 2026-12-06, the planning changes based on
`d01f005c` passed `git diff --check`, the local Markdown path and heading
check and `./gradlew --offline --no-daemon checkMarkdown -Pgoldberry.skipNative=true`
on JDK 25 with a private Gradle cache. With a temporary plugin supplying the
planned property types, `./gradlew --offline --no-daemon -p <fixture> help`
on Gradle 9.9.3 configured the Groovy and Kotlin application and library
examples and checked their assignments. Static checks cover Groovy and
Kotlin parity, `targets` as the sole setting in the standard `goldberry`
blocks and removal of the weaver override from the examples.
Local results are recorded below. Live hosted builds, cross-platform native
execution and Central publication remain open.

Use the guide's counter throughout. Include a Java style-class use, another
module with an identically named selector and an unrelated KDL file. Record
the exact IDEA and OpenIDE builds, KDL parser choice and IDE bytecode target.

1. **Gradle application plugin.** Use Gradle TestKit and a clean consumer
   directory with a test Maven repository. On stock JDK 25, `./gradlew run`
   opens the counter with packaged libraries. An unsupported host names the
   published targets. Inspect dependency graphs and packaged files on all
   four classifier targets. A core-only app resolves no Media or Vector
   classifier and a camera app obtains the required Media library. Inspect
   the Native Image invocation for the module path, classifier classpath and
   woven jar together. On each advertised target, use `nativeCompile` and
   `nativeRun` to confirm that the executable loads KDL, applies CSS and
   responds to a bound action without a library path override. Rebuild after
   a model or stylesheet edit and check the new behavior. Run the counter on
   an ARM application-image runner before advertising `linux-aarch64`
   executables. For an emulated Linux ARM64 experiment, measure build cost
   and run the executable on real ARM hardware.
   Resolve `dev.goldberry.application` from the test repository in both
   Groovy and Kotlin. Apply it by itself in a library and check the weaving
   lifecycle and dependency graph. Apply it with Gradle's `application`
   plugin in both declaration orders and check the launch and packaging
   tasks and classifiers. Check that `dev.goldberry.application` and
   `dev.goldberry.weave` each resolve the weaver from the plugin release and
   expose no separate weaver version option. Exercise the compatibility ID
   in a library and in an application using Gradle's `application` plugin.
   Verify its existing weave tasks and the application's own JVM flags and
   dependencies. Check that the compatibility ID adds no Goldberry
   launch tasks or classifiers. Build the counter with the [minimal Groovy and Kotlin DSLs](snapshot/goldberry-gradle-plugin.md#configure-the-application).
   Verify host defaults, build-file targets and the command-line override.
   Run `help` and `run` with stock JDK 25, repeat the JVM build with the
   configuration cache enabled, and run `nativeCompile` without a weave flag.
   Repeat with both JVM and native tasks in the same invocation in both orders.
   Verify the jar handed to the image compiler contains the woven classes and
   the counter's KDL and CSS. Supply a checked-in `reachability-metadata.json`
   with a conditional reflection registration. In the native executable,
   exercise that reflective lookup and a module resource registered only by
   Goldberry. Verify explicitly supplied metadata inputs also reach the
   compiler. Compare the user's metadata byte-for-byte before and after
   `nativeCompile` and `nativeImageMetadata`, then edit it and verify an
   image rebuild uses the new registration.
2. **Builds for another desktop.** From Linux, request Windows and macOS
   executable builds. Have each remote job check its OS and architecture
   before resolving classifiers and run a bounded smoke test. Check the
   embedded KDL, CSS and native library on each matching runner and collect
   the corresponding verified artifacts.
   Exercise an unavailable runner and a partial matrix failure. Unpack each
   portable JVM ZIP on its destination machine and launch with stock JDK 25.
   Run `run`, `distZip` and host `nativeCompile` without GitHub settings.
   Check macOS first-thread startup from a ZIP built on Linux. Verify the
   collected Unix executable mode, Windows suffix and recorded checkout SHA.
3. **Plugin publication.** Check the primary and compatibility marker POMs
   and their plugin descriptors in the [publication rehearsal](gradle-plugin-plan.md#5-publish-goldberry-gradle-plugin).
   Resolve each marker using the documented builds from the isolated Maven
   repository, then Central snapshots and the published release. Use clean
   Gradle user homes and verify that the implementation jar, weaver, toolkit
   and native classifiers have the same version.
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

#### Phase 1 local JVM verification

On 2026-12-07, the working tree based on `d01f005c` passed the local JVM
milestone on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3. The plugin
still compiles for Java 17 daemon compatibility. The isolated repository
held the published-form `2026.4-SNAPSHOT` BOM, toolkit, weaver and plugin
jar, both marker POMs, and the Linux classifier packaged from the existing
local native build.

```sh
goldberry_phase_repo=$(mktemp -d)
./gradlew --offline :native:gradle-plugin:publishToMavenLocal \
    :native:weaver:publishToMavenLocal :tooling:bom:publishToMavenLocal \
    :tooling:toolkit:publishToMavenLocal :common:publishToMavenLocal \
    :core:publishToMavenLocal :widgets:publishToMavenLocal \
    :native:libgoldberry:publishToMavenLocal :native:libgoldberry:nativeJarLinuxX64 \
    -Pgoldberry.skipNative=true -Dmaven.repo.local="$goldberry_phase_repo"
cp native/libgoldberry/build/libs/goldberry-natives-2026.4-SNAPSHOT-linux-x64.jar \
    "$goldberry_phase_repo/dev/goldberry/goldberry-natives/2026.4-SNAPSHOT/"
./gradlew --offline :native:gradle-plugin:test :native:weaver:test \
    :build-logic:test checkMarkdown -Pgoldberry.skipNative=true \
    -Pgoldberry.consumer.repository="$goldberry_phase_repo" -Pgoldberry.consumer.offline=true
```

All five published-consumer TestKit cases passed. The modular counter
launched and passed its Offscreen JUnit test with both DSLs, including a
configuration-cache reuse run. The two plugin declaration orders, standalone
library weaving, legacy application launch arguments and the version-drift
diagnostic passed. A separate clean checkout of the fixture ran the same
Groovy counter and test through the checked wrapper. Its smoke assertion
checks a CSS-painted pixel, dispatches the KDL button action and reads back
the bound label. The unit tests cover classifier IDs and JVM flags for all
four published hosts. The full check passed 17 Gradle plugin tests, 110
weaver tests, 446 build-logic tests and `checkMarkdown`. The module-path
Showcase launch painted three frames on the SDL dummy driver.

```sh
./gradlew --offline :example:run -Pgoldberry.skipNative=true \
    -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
    -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
```

Desktop launches on Windows, macOS and Linux AArch64 remain open.
[Standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)

#### Phase 2 portable JVM verification

On 2026-12-07, the working tree based on `d01f005c` passed 25 Gradle plugin
tests, including eight isolated Maven consumer tests, 446 build-logic tests
and `checkMarkdown` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.
The Phase 1 Maven rehearsal repository was extended with the published
`2026.4-SNAPSHOT` core, Media and Vector classifiers for all four targets,
and the matching Camera and HTML Java artifacts plus the Linux x64 litehtml
classifier. The classifier payload headers and checksums were verified.

```sh
./gradlew --offline :native:gradle-plugin:publishToMavenLocal \
    -Pgoldberry.skipNative=true -Dmaven.repo.local="$goldberry_phase_repo"
./gradlew --offline :native:gradle-plugin:test :build-logic:test checkMarkdown \
    -Pgoldberry.skipNative=true -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.repository="$goldberry_phase_repo" \
    -Pgoldberry.consumer.portableRepository="$goldberry_phase_repo"
```

The TestKit runs checked Groovy targets, the Kotlin CLI override, ZIP, TAR
and unpacked installation contents, and configuration-cache reuse. The
Camera dependency brought in Media transitively, Vector was included when
declared, and the HTML adapter appeared only after explicitly adding its
classifier. The local `run` classpath resolved host libraries even when the
archive targeted other platforms. An off-host ZIP built with the host
classifier absent. Requesting the missing classifier named its artifact.

The checked wrapper built an all-target ZIP from the standalone counter.
Each packaged core classifier matched its Maven input byte-for-byte, and
the extracted launcher passed `--smoke` on stock Linux JDK 25 with strict
native access. The Windows batch script used the expected module path and
application arguments. A launcher probe simulated Darwin and verified the
conditional `-XstartOnFirstThread` argument. Execution on Windows x64,
macOS AArch64 and Linux AArch64 remains open.
[Standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)

#### Phase 3 host native verification

On 2026-12-12, the Linux x64 spike used the Phase 2 published-form
`2026.4-SNAPSHOT` counter artifacts, Gradle 9.9.3, Native Build Tools 1.1.18,
GraalVM CE 25.4.4.1.1 and GCC 15.2. Replacing the Native Build Tools
classpath and passing raw `--module-path` and `--module` arguments produced
an executable with a modular entry point and the selected classifier on the
compiler classpath. `nativeRun` then failed to find the core shared library.
The published FFM registrations describe the downcalls. The classifier
payload also needs an explicit resource registration. A GraalVM JVM trace
using the same woven jar and classifier passed the counter smoke and
recorded that resource. [Native Build Tools options](https://graalvm.github.io/native-build-tools/latest/gradle-plugin#native-image-options) · [ADR-0785](snapshot/adr/0785-one-gradle-application-plugin-owns-desktop-launches.md)

The consumer plugin uses a typed compiler task, tracks explicit metadata
paths and keeps the tracing output separate. The opt-in counter test covers
`nativeCompile`, `nativeRun`, `nativeImageMetadata`, task order with `run`,
and rebuilds after editing source metadata, a model and CSS. It exercises
conditional application reflection, an external configuration directory,
a generated module resource and a KDL action after painting the stylesheet.

```sh
./gradlew --offline :native:gradle-plugin:publishToMavenLocal \
    -Pgoldberry.skipNative=true -Dmaven.repo.local="$goldberry_phase_repo"
./gradlew --offline :native:gradle-plugin:test :native:weaver:test checkMarkdown \
    -Pgoldberry.skipNative=true \
    -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.repository="$goldberry_phase_repo" \
    -Pgoldberry.consumer.portableRepository="$goldberry_phase_repo" \
    -Pgoldberry.consumer.graalvmHome="$GRAALVM_HOME"
```

All 33 Gradle plugin tests, 110 weaver tests and `checkMarkdown` passed.
The published counter ran without a library override. `nativeRun` reused
the executable, both orders with JVM `run` passed, and the source metadata
matched byte-for-byte after compilation and tracing. Editing conditional
metadata triggered an image rebuild and enabled the revised reflective
lookup. Editing the model and stylesheet produced the new counter value
and paint in both the JVM and the freshly rebuilt executable.

The offline TestKit run used `GRADLE_RO_DEP_CACHE` with a copy of the
populated Gradle dependency cache. The standalone Kotlin counter ran
`./gradlew --offline --configuration-cache nativeImageMetadata --args=--smoke`
twice. It passed both times and reused the configuration cache on the second
run. All 446 build-logic tests passed with `gradle --offline -p tooling/build-logic test`
in a temporary source copy after the workspace catalogue scan encountered
an inaccessible `.codex` entry. The guide-link check passed for the changed
plugin sources. The repository-wide helper reported existing specification
citations in Media sources. The [module-path Showcase launch](#phase-1-local-jvm-verification)
painted three frames on the SDL dummy driver.

The GraalVM 25.4.4.1.1 spike with `--exact-reachability-metadata` hit the
core loader's first resource lookup in the named module before reaching
its classifier classpath lookup. The host acceptance runs use GraalVM's
default registration mode.

Each target needs a JDK 25 GraalVM and its native linker. The Showcase
workflow provides the runner baselines and uses GraalVM CE 25.6.5.1. The
consumer checks on macOS AArch64, Windows x64 and Linux AArch64 remain open.
[Showcase matrix](../.github/workflows/showcase.yml) · [Standalone counter](../native/gradle-plugin/src/test/fixtures/counter/README.md)

#### Phase 4 hosted build verification

On 2026-12-12, the Gradle plugin suite ran on Temurin 25.0.5.1 and Gradle
9.9.3 with the published-form Maven repository from Phase 2. It passed 63
tests and `checkMarkdown`. The opt-in Phase 3 image rebuild test was skipped
in this run. TestKit exercised a local collection with the configuration
cache, an off-host task graph and a dirty mixed checkout with stale outputs.
The local case failed if it read the GitHub token provider. The GitHub
fixtures exercised exact SHA dispatch, polling, partial failures, queued
timeouts, run-scoped artifact collection, bounded downloads and credential
handling on redirect. The artifact tests checked Windows executables, Unix
TAR modes and rejection of invalid archives and manifests. The changed
plugin sources passed the guide-link check.

```sh
./gradlew --offline :native:gradle-plugin:publishToMavenLocal \
    -Pgoldberry.skipNative=true -Dmaven.repo.local="$goldberry_phase_repo"
./gradlew --offline :native:gradle-plugin:test checkMarkdown \
    -Pgoldberry.skipNative=true \
    -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.repository="$goldberry_phase_repo" \
    -Pgoldberry.consumer.portableRepository="$goldberry_phase_repo"
```

The offline suite used `GRADLE_RO_DEP_CACHE` with a copy of the populated
Gradle dependency cache. The starter workflow's Python steps passed local
checks for runner mapping, revision validation, invalid input, Unix and
Windows packaging, and failed or timed-out smoke tests.

A clean standalone counter using the published plugin ran
`./gradlew --offline --configuration-cache goldberryBuildTargets` with
GraalVM CE 25.4.4.1.1 and GCC 15.2 on Linux x64. Gradle compiled the image and
collected it under `build/goldberry/targets/linux-x64/hello`. Running the
collected binary with `--smoke` passed. Its manifest matched the checkout's
commit and recorded a clean local build. The GitHub token provider was
deliberately configured to fail on access and was unused.

Live acceptance needs a pushed consumer project with the workflow and
matching plugin and toolkit artifacts available to the runners. Request
Windows x64 and macOS AArch64 together from Linux and examine both collected
logs. Verify Linux AArch64 on its own runner before advertising that
executable target. Exercise a queued runner and a failing matrix leg on
GitHub. These live checks remain open.
[Counter workflow](../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml) ·
[Workflow dispatch API](https://docs.github.com/en/rest/actions/workflows?apiVersion=2026-03-10#create-a-workflow-dispatch-event) ·
[Run artifacts API](https://docs.github.com/en/rest/actions/artifacts?apiVersion=2026-03-10#list-workflow-run-artifacts)

#### Phase 5 plugin publication verification

On 2026-12-12, the working tree based on `d01f005c` staged the
`2026.4-SNAPSHOT` publications into an empty Maven repository with Temurin
25.0.5.1 and Gradle 9.9.3 on Linux x64. The offline `publishToMavenLocal`
rehearsal used the [release runbook flags](releasing.md#rehearsing-locally)
and reused the native inputs from the Phase 2 classifier jars. Desktop,
Media and Vector supplied all four targets. The available litehtml input
supplied Linux x64, and Gradle warned that the other three litehtml
classifiers were missing from this snapshot rehearsal.

The publication test reads both marker POMs and the staged implementation
jar. It checks the exact implementation coordinates, plugin descriptors,
packaged version and entries in the sources and Javadoc jars. The consumer
tests build the Groovy and Kotlin counters, exercise both markers in
libraries and launch the existing weave-only application. Gradle resolves
the plugin through `pluginManagement` in those builds. The Gradle suite
passed 68 plugin tests, 447 build-logic tests and `checkMarkdown`. The
opt-in GraalVM image rebuild test was skipped in this JVM run.

```sh
./gradlew --offline :native:gradle-plugin:test :build-logic:test checkMarkdown \
    -Pgoldberry.skipNative=true -Pgoldberry.consumer.offline=true \
    -Pgoldberry.consumer.repository="$goldberry_rehearsal/maven" \
    -Pgoldberry.consumer.portableRepository="$goldberry_rehearsal/maven"
```

Two separate copies of the counter outside the checkout ran the checked
wrapper with fresh Gradle user homes. Both the Groovy and Kotlin builds
passed `./gradlew --offline run --args=--smoke test` against the staged
repository with `goldberry.version=2026.4-SNAPSHOT`.

The public Central snapshot metadata check returned HTTP 404 for
`dev.goldberry.application` and HTTP 200 for `dev.goldberry.weave` at
`2026.4-SNAPSHOT`. The hosted rehearsal and verification against a snapshot
from this revision and the numbered release remain open.
[Central snapshots](https://central.sonatype.com/repository/maven-snapshots/) ·
[Publish workflow](../.github/workflows/publish.yml)

### Browser target acceptance

The spike is pending owner review. The compiler survey in the plan is dated
2026-11-21 at `5998561b`. The local GraalVM Community Edition 25.2.4, 25.3.4
and 25.4.4.1 installations had no `lib/svm/tools`. The local headless Firefox
snap refused to run beside an open session. Refresh upstream and compatibility
evidence during the spike. [Browser target plan](web-target.md)

| Phase | Check |
|---|---|
| 0. Compiler and rendering spike | Compile `:common` and the pure-Java slice of `:core` (CSS, KDL, widget and element trees, layout model) through TeaVM 0.16 Wasm GC and through Web Image if an Oracle GraalVM 25.1+ build is available. Record refusals including missing classes, bootstraps, reflection and `ServiceLoader`. Build Blend2D with `BLEND2D_NO_JIT`, HarfBuzz and Yoga with Emscripten. Render a button with text and a shadow in a C test and compare with the desktop golden under RASTER tolerance. Show pixels in the browser after the compiled Java code calls the module and reads the Blend2D buffer through a `ByteBuffer`. Measure the compiled toolkit, Wasm C libraries and fonts. Record the results before choosing the compiler and drawing path. |
| 1. Core compilation | `:core` and `:widgets` compile for the browser target in CI. |
| 2. Native bindings | The core text and paint tests that need no window pass in a headless browser. |
| 3. Browser backend | Run the counter in Chromium and Firefox. Check text input, scripted IME composition, resizing and HiDPI. |
| 4. Showcase | Capture the browser-supported screens in headless Chromium with Playwright and compare with desktop goldens under RASTER tolerance. Exercise Firefox manually initially. |
| 5. Packaging and CI | Run the browser CI lane on each push and stage the guide section. |

## Document views and UI sound checks

### Document sources and highlighting

- Inflate `html-view` and `markdown-view` with registered document sources.
  Exercise the `bind=` override, literal fallback, unknown names and invalid
  markup.
- Exercise the provider and plain-code fallback for named Markdown fences and
  HTML code blocks. Check selection and copy offsets in the original text.
  [Document and sound plan](document-and-sound-plan.md#first-implementation)

### Large Markdown previews

Measure parsing, styling, layout and mounted elements on the same large note.
Compare sectioned, continuous and full views with parsing excluded from the
first-frame measurements. Traverse to distant links and tasks by Tab and check
document-wide selection. Measure parsing separately before revisiting
incremental parsing. [Recorded Markdown results](#continuous-markdown-viewport)

### Engine-backed HTML

- Use the offline report, mixed-language article and invoice for reflow.
  Exercise the bundled font, prepared stylesheet and images, borders,
  gradient stops and nested rounded clips. Keep the unsupported paint cases
  in the production suite. Compare batched paint pixels and timing.
  [Probe procedure](../tooling/tools/litehtml-probe/README.md#retained-probe-limits) ·
  [Batch benchmark](#batch-benchmark) · [Text width profile](#text-width-profile)
- Follow link regions and semantic order through a resize. Exercise keyboard
  links and a fixed-size outer window with a resizable mounted pane. Include
  nested landmarks, links without author IDs, pointer activation for an
  `aria-hidden` anchor, clips, stacking and original destination delivery.
  [Retained resize](#links-and-semantics-after-resize) ·
  [Keyboard focus](#keyboard-focus-projection) ·
  [Mounted pane](#mounted-document-pane) · [Rounded overflow](#rounded-overflow-hits)
- Check the extent and pixels of a non-square image before and after a
  viewport resize. For a scalable image, verify intrinsic dimensions and
  raster pixels at the changed paint size. Use a map-only resolver with
  relative, URL-shaped and UTF-8 names. Check that the layout worker receives
  each distinct name once, including misses, and that replacing the resolver
  shows the new image. A missing `img` shows alt text and an unresolved
  background image leaves the paint beneath it visible. A throwing resolver
  or a callback exceeding the row budget reaches Java after the downcall and
  leaves the prior frame readable.
  [Prepared-image results](#prepared-images)
- Before publication, run the named JDK 25 consumer with matching core
  renderers on Linux x64 and AArch64, macOS AArch64 and Windows x64. Exercise
  present and missing classifier paths, include litehtml and Gumbo licence
  notices, and run Native Image checks on supported targets.
  [Classifier rehearsal](#platform-classifier-rehearsal) ·
  [Hosted classifier results](#engine-backed-html-promotion)

### UI sound device checks

Exercise short PCM cue ownership, queue limits and device failure on the SDL
dummy driver. On a physical desktop audio device, play repeated cues over
audible Media playback while keeping microphone capture active. Watch audio
device ownership and confirm that all references are released at shutdown.
[Recorded sound checks](#ui-sounds-with-media-and-recording)

## GPU

| Area | Verification |
|------|--------------|
| HDR output | On an HDR display, exercise a supported HDR10 or extended-linear swapchain. Keep toolkit UI at SDR reference white and verify that the scene can draw above it. Media tone-maps HDR for SDR. [Colour decision](../book/src/adr/0659-hdr-and-wide-gamut-video-is-tone-mapped-to-sdr.md) |
| Windows hardware ray tracing | Run `HardwareRayTracerTest` with `goldberry.raytracing.required`, `:optional:gpu:rayTraceProbe` and the ray-traced Showcase room on a Windows machine with a Vulkan ray-tracing GPU. [Ray-tracing guide](../book/src/components/gpu.md#ray-tracing) |
| macOS hardware ray tracing | Check which ray-tracing capabilities a real Metal device and MoltenVK expose. Use the existing lighting reference for any candidate tier. [Vulkan tier decision](../book/src/adr/0666-rays-are-traced-on-a-vulkan-device-of-the-toolkits-own.md) |
| In-place composition (T-30) | Run a composited window on Metal and Direct3D 12. Record the selected upload path and exercise repeated damaged frames and fallback. Measure memory and transfer costs with the upload benchmark and runtime device probe. [In-place composition](../book/src/components/gpu.md#a-composited-window-paints-in-place-too) |
| Desktop recovery | Move composited windows between displays with different scales and refresh rates. Test recovery from a GPU switch or device loss and check the CPU fallback. [Presentation decision](../book/src/adr/0480-windows-present-through-the-gpu-by-default-and-on-the-cpu-where-it-cannot.md) |
| Showcase and Media presentation | Run `:example:gpuTest` for the Showcase room and `:optional:media:gpuTest` for video parity on the target driver when changing presentation. Linux and macOS workflows run native and optional GPU tasks. [Local GPU and Media results](#local-gpu-and-media-verification) |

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
  The target is 5 MB stripped and the build fails above 6 MB. The Linux x64
  library was 3.7 MB stripped compared with 6.7 MB for the former five FFmpeg
  libraries.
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
  [Local GPU and Media results](#local-gpu-and-media-verification)
- Historical Media measurements include 264 ms of audio latency on a
  Bluetooth headset and 0.5 ms to upload a staged 4K frame. The earlier path
  took 2.6 ms for NV12 and 5.1 ms for P010.
  [GPU uploads](../book/src/components/gpu.md#uploads)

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
The 2026-12-06 focused run on the GTX 1660 Ti passed the other nine
byte-exact rows and skipped both AV1 rows because the selected device does
not decode either profile. The profile assertions and software decoding
exercise separate paths.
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

The Linux x64 native Showcase passed the mouse, keyboard and undo checks on
X11 and Wayland on 2026-11-27. The X11 check first exposed keyboard activation
placing the popup offscreen after scrolling. The rebuilt image anchored the
menu to the painted field bounds and passed the repeated check under Xvfb.
[Keyboard context menu decision](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0208-a-context-menu-answers-the-keyboard.md)

## Design and web-view checks

### Widget accessibility and layout

Exercise keyboard focus and operation, semantic names and roles, both
themes, contrast, reduced motion and opaque materials for reduced
transparency. Check layout through 150% text scale, the reserved scroll
gutter, and 32 px targets where the control design calls for them.
[Design baseline](design-system.md#4-accessibility-baseline) ·
[Widget development checks](#widget-development-checks)

### Chart dashboard

- Check markup registration and the staged sample against the real catalogue.
  Verify that a bound model update displays the new cards in application order.
- Check that missing actions leave no controls, that duplicate and blank IDs
  and blank titles are rejected, and that edit and remove report the correct
  ID after a title or order change.
- On the Showcase Charts screen, exercise Add chart, Edit, Remove, Save and
  Cancel. Check that card actions have accessible names and work by keyboard.
  Review the card layout in light and dark themes.

Verified on Linux x64 with Temurin 25.0.5.1 and the existing Linux x64 native
library. Offscreen checks exercise two card widths in both Nord themes, verify
plot height, and check that a bound chart keeps its element through model
updates. The Showcase test opens the editor with Enter, verifies title focus,
saves a title and chart type, cancels a draft, and removes the chart.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline :widgets:test --tests '*ChartDashboardTest' \
  --tests '*ChartsGoldenTest' --tests '*ChartInputTest' --tests '*WidgetCatalogTest' \
  --tests '*ClassNamespaceTest' :example:test --tests '*DashboardCardTest' \
  --tests '*ChartsChapterTest' --tests '*BookMarkupTest' --tests '*SearchIndexTest' \
  --tests '*GalleryDocsTest' -Pgoldberry.skipNative=true -Dgoldberry.native.library="$native_library"
./gradlew --offline :build-logic:test :widgets:test --tests '*ChartDashboardTest' \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so
./gradlew --offline :core:spotlessJavaCheck :widgets:spotlessJavaCheck :example:spotlessJavaCheck
./gradlew --offline :example:run -Pgoldberry.skipNative=true -Pgoldberry.example.screen=charts \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
  -Dgoldberry.native.library="$native_library"
```

All 118 selected widget tests, 163 selected Showcase tests, 441 included
build tests and the Java formatting checks passed. The renderer-free run
passed three dashboard cases and skipped the two painted cases as expected.
The Charts Showcase presented three frames on the module path.

With the same native library, the search index and affected images were
regenerated with `:example:test --tests '*SearchIndexTest*'` and
`:example:test --tests '*ShellGoldenTest.home' --tests '*ScreenPicturesTest.everyScreenIsCurrent'`,
each with `-Dgoldberry.golden.update=true`. The new dashboard added one index
row and changed the chart count in the Home golden and ten guide images.
Without the update flag, all 18 guide screen pictures, the Home golden, the
three search tests and the dashboard editor passed. The 31 Showcase gallery
pictures passed with `--tests '*GalleryGoldenTest.everyScreen'`. Manual
desktop checks remain open.
[Dashboard guide draft](snapshot/charts.md#chart-dashboard)

### Comparison and schedule charts

- Verify signed waterfall changes, the final balance, and pointer and keyboard
  readings. Confirm that the bullet chart exposes its measured value, target
  and band limits, including on a nonzero scale.
- Verify state lane grouping, Gantt progress over the task's scheduled
  interval, time labels, and pointer and keyboard readings. Exercise validation
  on invalid inputs and render both Nord themes.
- Inflate the staged KDL examples, add the four charts in Showcase, check
  dashboard chart type changes and preserve the card's ID. Run the module-path
  Showcase and update affected image pins and the search index.

The Linux x64 checks use Temurin 25.0.5.1 and the existing renderer library.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline :build-logic:test :widgets:spotlessJavaCheck :example:spotlessJavaCheck \
  :widgets:test --tests 'dev.goldberry.widgets.data.*' --tests 'dev.goldberry.widgets.arch.*' \
  --tests '*WidgetCatalogTest' --tests '*ChainingTest' --tests '*ImmutabilityTest' \
  --tests '*WidgetParityTest' :example:test --tests '*DashboardCardTest' \
  --tests '*ChartsChapterTest' --tests '*BookMarkupTest' --tests '*GalleryDocsTest' \
  --tests '*SearchIndexTest' --tests '*ShellGoldenTest.home' \
  --tests '*GalleryGoldenTest.everyScreen' --tests '*ScreenPicturesTest.everyScreenIsCurrent' \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$native_library"
./gradlew --offline :example:run -Pgoldberry.skipNative=true -Pgoldberry.example.screen=charts \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
  -Dgoldberry.native.library="$native_library"
```

All 876 selected widget tests, 219 selected Showcase tests, 441 included
build tests and the Java formatting checks passed. The dashboard rendered and
switched to all four chart types in both Nord themes. The interval charts use
their natural row heights, with a regression check that the painted chart and
Edit control have separate bounds. The module-path Showcase presented three
frames on the dummy driver. Manual desktop checks remain open.

Without the renderer, nine model and markup cases ran and the five painted
cases skipped as expected.

```sh
./gradlew --offline :widgets:test --tests '*BulletChartTest' --tests '*WaterfallChartTest' \
  --tests '*StateTimelineTest' --tests '*GanttChartTest' -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/nonexistent/libgoldberry.so
```

Regenerate the Showcase pictures and search index with the same renderer flags.

```sh
./gradlew --offline :example:test --tests '*SearchIndexTest*' -Dgoldberry.golden.update=true \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$native_library"
./gradlew --offline :example:test --tests '*ShellGoldenTest.home' \
  --tests '*GalleryGoldenTest.everyScreen' --tests '*ScreenPicturesTest.everyScreenIsCurrent' \
  -Dgoldberry.golden.update=true -Pgoldberry.skipNative=true -Dgoldberry.native.library="$native_library"
```

The search update added four cards. The picture pass updated the Charts
gallery and guide crop, the Home count, and the Charts navigation count in
ten guide images. Without the update flag, all 31 gallery cases, 18 guide
screens, the Home golden and three search cases passed.
[Guide draft](snapshot/charts.md#waterfall-chart)

### Snapshot shortcut and quality-gate regressions

Snapshot run `47674123948` at `4194cac7` failed five jobs. The Linux Java,
Linux native and macOS and Windows build logs all reported the toolkit
shortcut key `PLUS` absent from the platform lookup. The keypad Add
mapping gives it its own key across the three platform tables. The main
keyboard's Shift+Equals chord still has its own mapping. Qodana run
`47674123782` reported five gating warnings across plot and chart code.
Those sites now use explicit signed-zero handling, primitive comparisons,
and corrected coordinate names. [Snapshot workflow](https://github.com/DigitalSmile/goldberry/actions/runs/47674123948) ·
[Qodana SARIF artifact](https://github.com/DigitalSmile/goldberry/actions/runs/47674123782/artifacts/15998467234) ·
[Shortcut decision](../book/src/adr/0711-global-shortcuts-are-asked-of-the-desktop.md)

The focused check ran 82 tests on JDK 25 with the existing Linux x64
renderer. All passed, including 14 core global-shortcut cases, 17 native
key-code cases, 42 plot cases and nine bullet and waterfall cases. Spotless
passed for the four touched modules. The Java-only Snapshot lane passed in an
isolated checkout with the CI fixes. It executed 10,541 tests and skipped
4,843 cases that require optional libraries or native features. The local
Qodana 2026.3 full scan reached analysis and hit its container memory limit.
The five-file retry stopped at JDK 25 module SDK validation. Hosted jobs
still need a run of the updated tree.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline --continue -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library="$native_library" \
    :core:test --tests '*GlobalShortcutsTest' \
    :native:libgoldberry:test --tests '*HotkeyCodesTest' \
    :optional:plot:test :widgets:test --tests '*BulletChartTest' --tests '*WaterfallChartTest' \
    :core:spotlessJavaCheck :native:libgoldberry:spotlessJavaCheck \
    :widgets:spotlessJavaCheck :optional:plot:spotlessJavaCheck
./gradlew --offline --no-daemon --continue build checkLicenses checkMarkdown \
    -Pgoldberry.skipNative=true
```

### TeX parser quality gate

Qodana on `b747013e` reported one new High `JavacQuirks` finding. The
57-entry TeX symbol table let javac infer the types of its generic varargs
call from all the entries. `Map.<String, String>ofEntries` specifies the
types at the call. The parser tests cover aliases, case-sensitive command
names and distinct glyphs for variant commands.
[Hosted job](https://github.com/DigitalSmile/goldberry/actions/runs/47680895093/job/146181430442) ·
[SARIF artifact](https://github.com/DigitalSmile/goldberry/actions/runs/47680895093/artifacts/16000219079) ·
[Decision](snapshot/adr/0784-formulas-share-the-text-baseline.md)

Snapshot, CodeQL and Pages passed on that revision.
[Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/47680895059) ·
[CodeQL](https://github.com/DigitalSmile/goldberry/actions/runs/47680895050) ·
[Pages](https://github.com/DigitalSmile/goldberry/actions/runs/47680895071)

On Linux x64 and Temurin 25.0.5.1, all 29 parser cases and Math's Spotless
check passed in the working tree based on `b747013e`. In the cached
Qodana 2026.3 image, `javap -p -c` on `JavacQuirksInspectionVisitor`
confirmed that the inspection skips calls with explicit type arguments.
The offline scan stopped at Qodana's startup endpoint check.

```sh
./gradlew --offline --no-daemon -Pgoldberry.skipNative=true \
    :optional:math:test --tests '*TexParserTest' :optional:math:spotlessJavaCheck
```

The Java-only build, licence check and Markdown check passed with the native
libraries explicitly absent. Of 15,429 JUnit cases, 10,579 passed and 4,850
skipped. The Math suite passed 34 cases with one renderer-dependent skip.

```sh
absent_dir="$(mktemp -d)/absent"
./gradlew --offline --no-daemon --continue build checkLicenses checkMarkdown \
    -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library="$absent_dir/libgoldberry.so" \
    -Pgoldberry.media.libdir="$absent_dir/media" \
    -Pgoldberry.vector.libdir="$absent_dir/vector"
```

### TeX formulas and Markdown

- Parse fractions, roots, scripts and rectangular matrices. Check bounds on
  depth and source length and confirm that invalid TeX remains readable.
- Lay out a fraction between two words at 16 and 26 logical pixels. Verify
  one shared baseline, width and room above and below, including wrapped
  lines. Check a matrix with unequal columns and delimiters.
- Inflate `math-view` through the widget catalogue, verify binding and
  semantic text, and keep the view out of keyboard focus order. Check that
  Markdown is opt-in and copies selected TeX with its source delimiters.
- Check the Showcase Markdown screen and the optional artifact's BOM and
  toolkit scope. Launch the Showcase on the module path. Check standalone
  math without the HTML module and Markdown without a formula provider.

On JDK 25 with the existing Linux x64 renderer, all 24 math tests and 119
focused core paragraph tests passed. The HTML module ran 455 tests with 33
litehtml probe and retained-layout cases skipped. Its Markdown cases cover
the parser opt-in, literal fallback and clipboard delimiters. A direct native
paint check at 16 and 26 pixels kept ink inside the advertised bounds for a
nested root and fraction and a parenthesized matrix. A named consumer loaded
`math-view` from the generated catalogue and rendered with the HTML module
absent. A separate named Markdown consumer discovered the math renderer by
service. The generated POMs resolve Math through the BOM, list it as
optional in the toolkit and keep HTML out of the Math artifact's dependencies.

All 237 targeted Showcase tests passed, including guide markup, increased
text scale and 52 image comparisons with the update flag unset. The Markdown
screen presented three frames on the named module with SDL's dummy driver.
The Showcase gallery golden and the light and dark book screenshots show the
standalone matrix and the inline fraction. The included build passed all 445
checks. Math's `check` passed, including PMD, SpotBugs, Spotless and
Javadoc. With the renderer absent, 23 math tests passed and the literal
paint case skipped.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline --no-daemon :optional:math:check :optional:html:test \
    :core:test --tests '*Paragraph*Test' -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library="$native_library"
./gradlew --offline :optional:math:generatePomFileForMavenPublication \
    :tooling:bom:generatePomFileForMavenPublication :tooling:toolkit:generatePomFileForMavenPublication \
    -Pgoldberry.skipNative=true
./gradlew --offline :example:run -Pgoldberry.skipNative=true \
    -Pgoldberry.example.screen=markdown -Pgoldberry.example.frames=3 \
    -Dgoldberry.backend.videoDriver=dummy -Dgoldberry.native.library="$native_library"
./gradlew --offline :optional:math:test -Pgoldberry.skipNative=true \
    -Dgoldberry.native.library=/nonexistent/libgoldberry.so
```

Native Image and hosted desktop checks remain open.
[Guide draft](snapshot/math.md) · [Decision](snapshot/adr/0784-formulas-share-the-text-baseline.md)

### Scientific scatter plot

This entry records the first scatter milestone. Current Showcase verification
uses the [Plots screen](#scientific-plot-types-and-viewport).

- Inflate the staged `scatter-plot` sample through the optional widget
  catalogue. Check that the Java API snapshots its input and that Java and
  KDL reject malformed coordinates.
- Check rendered marker positions on irregular numeric axes, with adjacent
  values and a finite range whose span overflows. Check centring on a constant
  axis. Verify that pointer readings use distance in both dimensions, keyboard
  navigation follows input order and empty plots skip keyboard focus.
- Open the Showcase Charts screen on the module path. Verify the default
  styles, light and dark screenshots, and that adding the Java artifact to
  the BOM needs no platform classifier of its own.

The 2026-12-06 working tree based on `5ea8a491` uses Temurin 25.0.5.1 and the
existing Linux x64 renderer.
The 11 plot tests covered finite and immutable inputs, strict KDL inflation,
numeric pixel spacing, pointer and keyboard readings, and selection after a
mounted plot's points changed. Offscreen portraits of the Showcase thermistor
data confirmed the axis titles, coordinate readout and selection marker in
both Nord themes. All 443 build-logic and 217 selected Showcase tests passed,
including the staged KDL examples, search index and updated Charts images.
The named-module Showcase rendered three CPU frames on the SDL dummy driver.
Without the renderer, eight plot tests ran and the three painted tests
skipped. The generated POMs pin `goldberry-plot` in the BOM and list it as
optional in the toolkit POM. The plot artifact uses the existing renderer.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline :optional:plot:check checkMarkdown -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$native_library"
./gradlew --offline :optional:plot:test -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/nonexistent/libgoldberry.so
./gradlew --offline :optional:plot:generatePomFileForMavenPublication \
  :tooling:bom:generatePomFileForMavenPublication :tooling:toolkit:generatePomFileForMavenPublication \
  -Pgoldberry.skipNative=true
./gradlew --offline :build-logic:test :example:spotlessJavaCheck :example:test \
  --tests '*ChartsChapterTest' --tests '*SearchIndexTest' --tests '*GalleryDocsTest' \
  --tests '*BookMarkupTest' --tests '*GalleryGoldenTest.everyScreen' \
  --tests '*ScreenPicturesTest.everyScreenIsCurrent' -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$native_library"
./gradlew --offline :example:run -Pgoldberry.skipNative=true -Pgoldberry.example.screen=charts \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
  -Dgoldberry.native.library="$native_library"
```

The search index and Charts images were regenerated with the Showcase search
and picture tests using `-Dgoldberry.golden.update=true`, then checked without
it. Native Image packaging and desktop runs on other platforms remain open.
[Guide draft](snapshot/plots.md#scatter-plot) ·
[Decision](snapshot/adr/0782-scatter-plots-use-two-numeric-coordinates.md)

### Scientific plot types and viewport

- Check the histogram bin edges and counts, including constant and extreme
  samples. Check box quartiles, whiskers, outliers, and category ticks. Check
  grid coordinates, rectangular inputs, heatmap colours, contour interpolation
  and saddle cells. Inflate each documented node through the generated catalogue.
- Check pan, pointer-anchored wheel and pinch zoom, keyboard navigation, reset,
  clipping and data replacement. Ordinary wheel events must still scroll the
  surrounding page. Verify the viewport at both fitted and maximum zoom.
- Check all five cards on the separate Plots Showcase screen. Include it in
  search, capture both themes, and launch the named module on the CPU renderer.

The 2026-12-06 working tree based on `5ea8a491` used Temurin 25.0.5.1 and
the existing Linux x64 renderer. All 42 plot, 67 focused core input, and 443
build-logic tests passed. The plot tests covered captured drag, wheel routing,
pinch, keyboard pan and zoom, labels at maximum zoom, segment hit testing at
a clipped edge, and activation only after a click. Without the renderer, 36
plot tests passed and the six painted tests skipped. All 278 focused Showcase
tests passed, including 131 guide KDL samples, 32 gallery goldens, 20 guide
pictures, 33 enlarged-text cases, search and navigation. The Plots screen
painted three CPU frames on the named module with the SDL dummy driver.

```sh
native_library="$PWD/native/libgoldberry/build/native-artifacts/linux-x64/libgoldberry.so"
./gradlew --offline :optional:plot:check :build-logic:test checkMarkdown \
  :core:spotlessJavaCheck :core:test --tests '*PointerRouterTest' \
  --tests '*ShortcutTest' --tests '*PinchTest' -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$native_library"
./gradlew --offline :optional:plot:test -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/nonexistent/libgoldberry.so
./gradlew --offline :example:spotlessJavaCheck :example:test \
  --tests '*PlotsChapterTest' --tests '*ChartsChapterTest' --tests '*ShowcaseShellTest' \
  --tests '*GalleryDocsTest' --tests '*BookMarkupTest' --tests '*SearchIndexTest' \
  --tests '*GalleryGoldenTest.everyScreen' --tests '*ScreenPicturesTest.everyScreenIsCurrent' \
  --tests '*GalleryTextScaleTest' --tests '*ShellGoldenTest' -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$native_library"
./gradlew --offline :example:run -Pgoldberry.skipNative=true -Pgoldberry.example.screen=plots \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy \
  -Dgoldberry.native.library="$native_library"
```

The search index, gallery and shell goldens, and guide pictures were
regenerated with `-Dgoldberry.golden.update=true`, then checked without it.
The new Plots pictures are staged with the guide and show all five cards and
both colour legends in both themes. Physical trackpad input, other desktop
platforms and Native Image packaging remain open.
[Plots guide draft](snapshot/plots.md) ·
[Viewport decision](snapshot/adr/0783-scientific-plots-share-a-fitted-viewport.md)

### Chart palette

Check adjacent series slots in light and dark modes, including under
a custom theme. [Shipped palette](charts.md#21-what-ships-instead)

| Check | Nord's nine hues, used literally |
|---|---|
| Lightness band | **FAIL** — `nord13` at L 0.855, `nord8` at 0.775 |
| Chroma floor | **FAIL** — six of eight below C 0.10; they read as gray and stop doing identity work |
| CVD separation | WARN — `nord14`↔`nord13` ΔE 6.5 under protanopia |
| Normal-vision floor | **FAIL** — `nord9`↔`nord8` ΔE 8.5; two frost blues 5° apart in hue |
| Contrast vs surface | WARN — six of eight below 3:1 on white |

Five of six checks fail. The reason is visible in one line of measurement: Nord's
frost family spans **23° of hue** across its four members, and `nord9`/`nord10`
are 5° apart — the same hue at two lightnesses, which is an elevation ramp rather
than two identities.

**All six checks pass in both modes**: worst adjacent CVD ΔE 12.4 (protanopia),
worst normal-vision ΔE 21.9, every slot ≥ 3:1 on its surface.

**The order is the safety mechanism, and it was searched rather than chosen.** All
40 320 orderings were scored against the validator in both modes; the sequence
above is the one maximising the worst adjacent pair. Ordering by hue wheel or by
Nord's own numbering both collapse — `nord12` orange beside `nord14` green is
ΔE 0.8 under deuteranopia, which is two series a reader cannot tell apart.

### Embedded web-view animation

Run the Showcase probe on a desktop with an embedded web engine.

```bash
./gradlew :example:webPumpProbe
./gradlew :example:webPumpProbe -Dgoldberry.webpump.seconds=30
```

It opens a page in a window of its own, animates a box in CSS, and reports three
counts a second through a binding. The summary lands in the log:

```
page animation: 10 reading(s) after the first: median 1.0 raf/s, 63.2 timeline/s,
125.0 timer/s — RAF_STARVED
```

Run the probe separately from `:example:test` on a desktop with a real
window and an embedded web engine.

#### What a healthy reading looks like

Roughly the display's rate for `raf` and `timeline`, and whatever the engine
clamps `setInterval` to. Firefox on a 100 Hz panel:

```
raf=60.9  timeline=—  timer=235.8
```

#### WebKitGTK 2.52.6 measurements

Measured 2026-09-21 on a GTX 1660 Ti, NVIDIA 610.57.04, GNOME Wayland,
100 Hz panel — see [ADR-0455]:

```
median 1.0 raf/s, 63.2 timeline/s, 125.0 timer/s — RAF_STARVED
```

The pump is fine, the engine composites on a ~16 ms clock, and
`requestAnimationFrame` fires about once a second — 0.3/s in a document with no
timers in it at all.

Three controls establish that this is nothing to do with the toolkit:

- Firefox, same machine, same document: **60 raf/s** — the probe works.
- Stock `MiniBrowser` on the same `webkit2gtk-4.1`, its own `gtk_main()`, no
  Goldberry: **the same 1.0 raf/s**. Same for the GTK4 `webkitgtk-6.0` build.
- A document with **no timers whatsoever**, beaconing from inside the frame
  callback: **0.3 raf/s**. So the probe's own `setInterval` is not the cause.

Software rendering and both GTK backends reproduced the result. The page
reported focus and visibility at the time. Recheck with the installed
WebKitGTK version and use MiniBrowser as the control when filing a WebKit
report. [Original probe notes](https://github.com/DigitalSmile/goldberry/blob/a6d3aaededb60120f7d3658ddf3dfbf4202c5ca6/docs/web-pump-probe.md)


#### Pump checks

The obvious suspicion is the pump, and the reasoning for it is good enough to be
worth refuting once. The event loop parks in SDL for up to 8 ms with GLib's file
descriptors outside that wait, and `goldberry_webview_pump` runs at most sixteen
`g_main_context_iteration` calls per turn. Both are real ceilings; neither was
the cause here. `timer` reads 125/s with no drift, which is every dispatch the
poll can deliver.

[ADR-0441] holds the reasoning about those two constants and the fd-wakeup that
would remove the 8 ms poll's cost. [ADR-0455] holds why it was not the answer to
this.

[ADR-0441]: ../book/src/adr/0441-a-web-page-is-a-window-not-a-box.md
[ADR-0455]: ../book/src/adr/0455-a-page-that-will-not-animate-is-measured-before-it-is-blamed.md

## Recorded results

Each result describes the revision or run it names. See [Open verification](#open-verification)
and the checks above for work still pending.

### Qodana project import

On 13 December 2026, the [first attempt](https://github.com/DigitalSmile/goldberry/actions/runs/49026523502/job/150800227022)
on `422f03b4` failed during Gradle import. Maven Central returned HTTP
429 for the JaCoCo report 0.8.16 POM on the build logic compile path.
The [second attempt](https://github.com/DigitalSmile/goldberry/actions/runs/49026523502/job/150809176423)
on the same commit imported the project. The [SARIF artifact](https://github.com/DigitalSmile/goldberry/actions/runs/49026523502/artifacts/16640651373)
from Qodana for JVM 2026.3.1 RC, build `QDJVM-263.8789`, reported one
new High `DataFlowIssue` and 94 new Moderate findings. The High finding
was the null argument to `refersTo` in `ResourceKeys.id`. The baseline,
profile and severity thresholds are unchanged.

On Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3, ran the following
checks with a private Gradle home and the installed Linux renderer.

```sh
flags=(--offline --max-workers=2 --no-build-cache -Pgoldberry.skipNative=true)
./gradlew "${flags[@]}" help :build-logic:test --rerun checkLicenses checkMarkdown
./gradlew "${flags[@]}" -p tooling/build-logic test --rerun
./gradlew "${flags[@]}" :core:test --tests '*StyleImagesTest' --tests '*BackgroundPlacementPaintTest' \
  :widgets:test --tests '*ImageCacheTest' :core:spotlessJavaCheck :widgets:spotlessJavaCheck :core:pmdMain
./gradlew "${flags[@]}" :core:test :widgets:test :native:gradle-plugin:test
```

All 455 build-logic tests passed both ways. The 29 image cases passed
with no skips. The full Core suite passed 6,391 and skipped four cases
requiring a desktop. Widgets passed 3,431. The Gradle plugin task was
up to date. An isolated JDK 25 probe explicitly cleared one weak
reference, verified that lookup removed it, preserved the second equal
owner's ID and allocated a fresh ID on re-registration. Spotless, Core
PMD, licence checks and Markdown passed.

The three configuration checks failed before setting the fourth attempt.
With Gradle's previous defaults a loopback Maven fixture exhausted the
three attempts after 45 seconds. With the updated properties and an empty
cache, three HTTP 429 responses were followed by successful POM and JAR
downloads. The pauses were 15, 30 and 60 seconds. HTTP 403 still stopped
after one request. [Download policy](snapshot/adr/0797-gradle-handles-dependency-download-retries.md)

IntelliJ IDEA 2026.3.1 inspected two isolated JDK 25 modules with
`ResourceKeys.java`, its null-marked package declaration and JSpecify
1.0.1. Running `bin/inspect.sh <project> <profile.xml> <results> -v2`
with `DataFlowIssue` enabled reproduced the warning on line 34 of
`422f03b4` and reported none on the corrected source. The full hosted
gate still needs a run containing the changes.

### Audit fixes

On 12 December 2026, working tree over `73c9bf84`, Linux x64, Temurin
25.0.5.1 and Gradle 9.9.3. The [original audit](test-and-dependency-audit.md)
records the 25 findings against the previous sources. The checks below
use the installed Linux x64 renderer and the same Media and Vector builds
as that audit. No classifier or ABI changed.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-repair/gradle"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
flags=(--offline --max-workers=2 --no-build-cache --continue -Pgoldberry.skipNative=true
  -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib"
  -Pgoldberry.vector.libdir="$PWD/build/ponytail-audit/vector/install/lib")
./gradlew "${flags[@]}" test :build-logic:test :optional:media:testWithoutGpu \
  testCodeCoverageReport checkLicenses checkMarkdown
./gradlew "${flags[@]}" :optional:spell:generatePomFileForMavenPublication \
  :optional:spell:generateMetadataFileForMavenPublication
./gradlew "${flags[@]}" :example:run :example:compileBenchmarkJava \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
./gradlew "${flags[@]}" :native:libgoldberry:gpuTest :optional:gpu:gpuTest \
  -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true
xvfb-run -a dbus-run-session -- ./gradlew "${flags[@]}" :native:libgoldberry:test \
  --tests '*Webview*Test' --tests '*ProbeProcessTest' --tests '*SdlTray*Test' \
  --tests '*TrayRequirementTest' -Dgoldberry.webview.required=true -Dgoldberry.tray.required=true
export GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true
flags+=(-Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true)
./gradlew "${flags[@]}" build checkLicenses checkMarkdown :build-logic:test
./gradlew "${flags[@]}" test testCodeCoverageReport -Pgoldberry.nativeImage=true \
  -Pgoldberry.coverage.both=true :build-logic:test checkMarkdown
node --test site/test/*.test.mjs book/test/*.test.mjs
python3 -B -m unittest discover -s tooling/tools/render -p 'test_*.py'
build/ci-trial-check/actionlint .github/workflows/linux.yml
git diff --check
```

- **Build.** The full offscreen build passed with the existing native
  installs. PMD, Javadoc and Spotless passed. Advisory SpotBugs reports
  still list findings and missing JSpecify annotations. Moved the image
  key lock to the private owner list and checked that the new class-lock
  warning disappeared.
- **Ordinary suites.** The reflective and woven runs each passed 15,516
  cases across the 18 main-build projects, with 177 capability skips and
  zero failures. Counting the latest 455 included-build cases once gives
  15,971 passes across 19 projects in each mode. The separate
  Media run without GPU passed 1,345 and skipped 98. Checked both Media
  suites for uncaught worker exceptions. Neither reported one.
- **Workflow and test quality.** The included build passed all 455 cases,
  including the negative release-job fixture and the two-version JaCoCo
  fixture. It used the full suite with no exclusions. Actionlint, 30 site and
  guide cases, four resize tests, licence checks, Markdown and Java
  formatting checks passed. Used `spotlessJavaCheck` on the nine changed
  projects that apply Spotless.
  Removed one trailing blank line in the plugin plan to clear the audit's
  formatting failure.
- **Coverage.** Checked the [project list](testing.md#3-coverage) against
  published libraries and Showcase. Both modes supplied 15 execution files
  and matching class directories, including Weaver. The XML contained
  3,603 distinct class entries, including 17 with different bytecode between
  runs. It contained no native bindings or generated widget catalogues.
  Independently analyzed each mode with JaCoCo and compared the sets of
  covered package, source file and line numbers. The combined XML matched
  the union exactly. Of 85,532 covered lines, ten appeared only in the
  reflective run and five only in the woven run. The two-version fixture
  exercises a different line in each mode and checks the complexity of a
  method with two decisions on one line. Another test rejects a missing
  execution session and an empty class directory.
  [Report semantics](snapshot/adr/0809-coverage-pairs-probes-with-the-tested-classes.md)
- **Images.** The 24 cache and style cases passed. Ten failed on the old
  production code. Named-module probes selected each CSS provider in turn
  and checked two loader orders, missing resources and crops. The tests
  also cover independent cancellation, retry, eviction and both ways of
  mutating a byte array. [Image ownership](snapshot/adr/0808-image-requests-share-pixels-within-a-resource-owner.md)
- **Media.** The first full run found a paused seek stuck at two seconds
  despite a playing status. Holding the demux thread after the flush
  reproduced it. Publishing the seek state before the worker can acknowledge
  the flush passed that schedule. The video error path also logged an
  uncaught second close. Three audio and video failure cases counted two
  closes before the fix and one after. All 86 focused playback cases then
  passed with clean stderr. In separate copies, delaying the three queue
  workers by 275 ms on one scheduler worker passed. Removing the abort
  signal, bypassing the audible tail, changing the decoder label or adding
  an unlisted Linux sibling callback each failed the expected check.
  Fixture tests cover early end, missing packets, repeated input after
  EOF, empty replay and excess output. The sanitizer selector
  `dev.goldberry.media.decoder.*` includes the moved `DecodersTest`.
- **Widgets and packages.** The nine UI suites and the spelling menu passed
  all 62 cases with one virtual thread scheduler worker. Injecting a popup
  assertion reached JUnit. Replacing `:root` with a class failed the density
  selector check. With `-Dgoldberry.native.library=/nonexistent/libgoldberry.so`,
  37 moved or loop suites found 253 cases, 47 passed, 167 aborted and 39
  were under aborted containers. Every abort cited missing Blend2D.
  The module-path Showcase painted three frames with the dummy driver
  and the benchmark sources compiled. Compared the old and new names
  of 86 classes in the Gradle outputs. All 86 new names resolved and the
  old class files were absent. `jdeps -verbose:class -filter:none` on
  Core, Media, Showcase and Spell confirmed the new implementation
  names and the removal of the shell model's screen factory references.
- **Desktop and GPU.** Ubuntu Xvfb extracted locally under the build directory
  ran all 44 selected tests with no skips, including six live tray tests,
  three WebKitGTK probes and two process guards. On lavapipe the native
  and optional GPU launchers passed 40 of 48 and 186 of 187 respectively.
  Other cases were skipped, aborted or unstarted. No failures. A no-op
  instead of the second wrong-thread call failed the second assertion.
- **Showcase GPU reference.** With no display, six SDL GPU cases failed
  at video startup. The offscreen driver exposed the known PNG filter
  failure in `gallery-gpu-drawn.png`. Rendered only
  `GalleryGoldenTest.gpuDrawn` with the toolkit's update flag in an
  isolated working directory. The result matched the
  [pre-audit render](#december-12-audit) byte for byte,
  SHA-256 `c430c95e6a38100ed1511e773dfe45dd19f995d0ea99b0d4a3a2c460bf8fd62a`.
  Compared every pixel with the checked-in reference. All 1,870 changed
  pixels were inside the last chapter chip, from (988, 107) through
  (1199, 134). Its title changed to “GPU rendering APIs and costs” in
  `3f37f5fb`. Replaced that single reference with the toolkit render.
  Tolerances and decoder checks are unchanged. All nine Showcase GPU
  tests then passed, alongside all 19 Media GPU tests on the reference
  sampler. Media and Vector each passed both host classifier tests.
- **Spell.** All 27 dictionary tests passed on the module path. A temporary
  consumer requiring only Core resolved the Spell provider through service
  binding and checked UTF-8 and Latin-1 dictionaries and suggestions.
  Checked `jar --describe-module`, the generated POM and Gradle metadata,
  including file hashes. Core is the sole direct Goldberry dependency.

The live checks used Linux software rendering. Hardware decoding, physical
GPU and audio devices, sanitizers, macOS first-thread behavior, Windows,
ARM and hosted artifact uploads remain separate platform checks.

### Test and dependency audit

On 12 December 2026 at `73c9bf84`, Linux x64, Temurin 25.0.5.1 and Gradle
9.9.3, the [audit](test-and-dependency-audit.md) checked the tracked Java
sources with the JDK compiler and compared class references with CodeGraph,
module descriptors and build configuration. No implementation changes.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
# Use a private Gradle home with the wrapper and dependencies already cached.
export GRADLE_USER_HOME="$PWD/build/gb-audit-dec12/gradle"
flags=(--offline --no-daemon --no-build-cache --max-workers=2 --continue -Pgoldberry.skipNative=true)
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew "${flags[@]}" test :build-logic:test testCodeCoverageReport
./gradlew "${flags[@]}" -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :optional:media:test :optional:vector:test :common:test --rerun :native:weaver:test --rerun \
  :optional:spell:test --rerun :tooling:assets:test --rerun :native:gradle-plugin:test --rerun
VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json ./gradlew "${flags[@]}" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.gpu.videoDriver=offscreen -Pgoldberry.gpu.required=true \
  :native:libgoldberry:gpuTest --rerun :optional:gpu:gpuTest --rerun :optional:media:testWithoutGpu
"$JAVA_HOME/bin/jdeps" -verbose:class -filter:none */build/classes/java/main/dev */*/build/classes/java/main/dev
node --test site/test/*.test.mjs book/test/*.test.mjs
python3 -B -m unittest discover -s tooling/tools/render -p 'test_*.py'
./gradlew "${flags[@]}" checkMarkdown :build-logic:test --rerun
git diff --check
```

The first run had six failures. The second passed with the recorded Media
and Vector libraries. The combined ordinary XML results across 19 suites
were 15,976 passed, 158 skipped and four failed. All four belong to
`SharedJavaWorkflowTest`, whose workflow was removed in the audited commit.
The default core library was the existing Linux x64 install. No native
libraries were rebuilt. The GPU runs reported 40 and 186 successful cases
with zero failures. Media without GPU passed 1,338 and skipped 98. Node
passed 30 and Python passed four. The [scope notes](test-and-dependency-audit.md#checks-and-limits)
list capability skips, negative checks and unrun lanes.

An isolated Gradle task printed `testCodeCoverageReport.executionData.files`
after configuration. The default invocation selected only the 15 reflective
files. With `-Pgoldberry.nativeImage=true` it selected only the 15 woven
files. Temporary
copies of 14 relocated test classes passed all 118 cases before and after
the moves with the renderer. See the [implementation checks](#audit-fixes).

The final included-build run repeated the four trial failures, with 452
tests passing. `checkMarkdown` reported only the extra blank line at the
end of [the existing plugin plan](gradle-plugin-building-plan.md), confirmed
unchanged from the reviewed commit. The audit's four Markdown files passed
the formatting check individually. Local link targets, source ranges,
inventory totals and `git diff --check` passed.

#### Package size review

On the same revision and JDK, the [package census](test-and-dependency-audit.md#packages-over-ten-types)
used `git ls-files '*.java'` and `JavacTask.parse()` to group direct top-level
declarations by package and source set. Above ten types, 22 production
packages contained 375 types and 24 test packages contained 433. Counting
only ordinary class declarations gave six and 23 packages respectively.

In scratch directories, compiled all 717 Core and 382 Media source files
with `javac --release 25 -proc:none -parameters -Xlint:exports --module-path`
using the original module descriptors and the two proposed moves. Compared
`jdeps -verbose:class -filter:none` output with the original production graph.
After translating the two names, all 4,701 outgoing type references matched.
Four new package pairs took the total from 3,982 to 3,986. The membership of
all 38 circular groups was unchanged.

Compiled the [test selection](test-and-dependency-audit.md#proposed-test-moves)
and its callers with JDK 25. Ran JUnit Platform 6.1.3 from each project
directory before and after, removing the old class names from the trial
outputs and using SDL's dummy driver. The native metadata tests locate
`main` beside `test`. The first flat scratch layout failed seven checks.
Restoring the sibling directories fixed the harness. The final results
matched case by case, with 315 passes in Core, 88 in Widgets, 18 in the
Showcase, 30 in the native project and 10 in Media. Six tray and three
WebView cases aborted on assumptions. The GPU-tagged first-thread tray
subclass compiled but was outside this selection.

These experiments used temporary copies. See the [audit fixes](#audit-fixes)
for the changes in the working tree.

### December 12 CI

On `a8f39aef`, [Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/48966194164)
reported the same Gradle validation failure in the Linux Java, Windows x64
and macOS AArch64 jobs. The shared `NativeApplicationExec` task lacked a
cache policy. Both concrete tasks run a host process. The base task now
declares why caching is disabled.

[Qodana](https://github.com/DigitalSmile/goldberry/actions/runs/48966194011)
reported 96 new findings. The gate rejected four High warnings. The three
TAR masks use named binary constants with the same owner, group and other
bits. Gradle 9.9.3 marks `getNativeImageCapable()` as incubating. A local
`UnstableApiUsage` suppression covers just the toolchain lookup that needs
that capability. The profile, baseline and thresholds are unchanged.

[Nightly](https://github.com/DigitalSmile/goldberry/actions/runs/48865232709/job/150266659939)
on `d01f005c` reported 101 misses over 101 renders of a settled document.
The inline fraction created a new span on each render. The join cache
compares spans by identity. Reuse is scoped to the renderer and its font
lifetime. [Formula decision](snapshot/adr/0784-formulas-share-the-text-baseline.md)

Local checks used Linux x64, Temurin 25.0.5.1 and Gradle 9.9.3 over
`8a54001e`. The isolated Snapshot checkout included the handoff and plugin
changes. The working tree also included the Nightly fix and the installed
Linux library.

```sh
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true build checkLicenses checkMarkdown :build-logic:test
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=2 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :native:gradle-plugin:validatePlugins :native:gradle-plugin:test \
  :core:test --tests '*Paragraph*Test' :optional:math:test \
  :example:benchmark --tests '*FrameBudgetBenchmark.aSettledDocumentShapesNothing' \
  :core:spotlessJavaCheck :optional:math:spotlessJavaCheck \
  :core:javadoc :optional:math:javadoc :build-logic:test --rerun checkMarkdown
```

The isolated Java build completed all 268 tasks. The ordinary suites passed
10,646 tests and skipped 4,865, predominantly native and renderer cases.
The additional Media run without GPU passed 961 and skipped 446. Plugin
validation, licence and Markdown checks passed.

In the working tree, 119 paragraph, 36 formula, 52 plugin and 447 build-logic
tests passed. Twelve plugin tests require published fixtures. Javadoc,
Spotless and the guide-link check for all 15 changed Java files passed.
The unchanged Nightly assertion passed with zero misses over 101 settled
renders, 434 requests in a frame and a cache capacity of 512.

Compared all four High annotations with the changed plugin sources and
verified the three masks against the original numeric values. The pinned
Qodana 2026.3 container stopped before analysis because its startup endpoint
was unavailable offline. [Hosted Qodana on `68e456aa`](https://github.com/DigitalSmile/goldberry/actions/runs/48970502544)
passed with no new High or Critical warnings. The 92 new Moderate findings
remain advisory. [Pages](https://github.com/DigitalSmile/goldberry/actions/runs/48970502600)
and [CodeQL](https://github.com/DigitalSmile/goldberry/actions/runs/48970502674)
also passed. All 36 [Snapshot jobs](https://github.com/DigitalSmile/goldberry/actions/runs/48970502633)
succeeded, including the three previously failing builds and the upload
to Maven Central. Uploads skip the local publication rehearsal and its
consumer test. The scheduled Nightly check remains open.

#### HTML classifier downloads

On 2026-12-12, [Snapshot on `a972164e`](https://github.com/DigitalSmile/goldberry/actions/runs/48982690845)
had one failed job out of 36. The [Linux x64 HTML check](https://github.com/DigitalSmile/goldberry/actions/runs/48982690845/job/150659583866)
restored a Gradle cache, then Maven Central returned HTTP 429 for jqwik,
jqwik-web, jqwik-time and jqwik-api during `:optional:html:compileTestJava`.
The other three HTML targets passed. Publication skipped.

On Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3 over `0ab0330f`, copied
the Gradle cache without the jqwik aggregate, web and time JARs. The original
classifier task failed on all three missing JARs. The updated task passed
all three classifier cases with the same cache. All three Markdown and
nine chart property tests passed with the standalone API and engine.
A clean checkout of the staged files passed the three classifier tests
without a core library override and all 452 build-logic tests. No tests
were skipped in these selections.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/html-ci/gradle"
./gradlew --offline --no-daemon --no-build-cache --max-workers=3 --continue \
  -Pgoldberry.skipNative=true -Pgoldberry.html.libdir="$html_native" \
  :optional:html:testNativesJar --rerun -Dorg.gradle.internal.repository.initial.backoff=15000 \
  :optional:html:test --tests '*MarkdownPropertyTest*' :widgets:test --tests '*SeriesPropertyTest*' \
  -Dgoldberry.native.library="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so" \
  :build-logic:test --rerun checkMarkdown checkLicenses
build/ci-trial-check/actionlint .github/workflows/html.yml
```

Here `html_native` held the installed Linux x64 litehtml adapter and notices.
A loopback Maven fixture served the jqwik API jar after two HTTP 429
responses. Gradle waited 15 and 30 seconds between attempts. A separate
HTTP 403 failed after one request. Actionlint 1.7.12, the license check
for 29 components and Markdown checks passed. The hosted result remains
open until a run includes the change.

#### Gradle download backoff

On 2026-12-12, verified the repository defaults over `c1dbd84d` on Linux
x64 with Temurin 25.0.5.1 and Gradle 9.9.3. The main build, standalone
build logic used by Pages and counter fixture each set
`systemProp.org.gradle.internal.repository.initial.backoff=15000`.
The [Shared Java trial](#shared-java-ci-trial) used the main build's default
in both its producer and consumer checkouts.

All three configuration checks failed before the change. A loopback Maven
fixture loaded each root's properties without a command-line override.
All three retried HTTP 429 after 15 seconds. The main build waited 30
seconds after a second 429 and recovered. A separate 403 stopped after
the first request.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
./gradlew --offline --no-daemon --no-build-cache --max-workers=2 --continue \
  -I .github/scripts/shared-java.gradle trialJavaBundle -Pgoldberry.skipNative=true \
  :build-logic:test --rerun checkMarkdown checkLicenses
./gradlew -p tooling/build-logic test --rerun --offline --no-daemon --no-build-cache --max-workers=2
build/ci-trial-check/actionlint .github/workflows/{html,nightly,shared-java-trial}.yml
bash -n .github/scripts/trial-natives.sh
```

All 454 build-logic tests passed in both the included and standalone
builds. The producer built the Java bundle and
the Markdown and license checks passed. Actionlint 1.7.12 and Bash syntax
checks passed. In a fresh checkout, the restored bundle ran 36 Linux x64
tests without compiling Java. These covered layout, WebView, select
goldens, Markdown and chart properties, and the HTML, Media and Vector
classifiers. No selected test skipped. Hosted platform checks remain open
with the trial.

The [plugin consumer tests](#phase-4-hosted-build-verification) used the
local rehearsal repository and read-only dependency cache. The off-host
ZIP test exhausted the machine's temporary storage quota on the first run.
With `java.io.tmpdir` pointed at a workspace directory, 73 plugin tests
passed, including the Groovy and Kotlin TestKit builds. The opt-in
GraalVM image rebuild skipped.

#### macOS classifiers and hot reload inspections

On 2026-12-12, [Snapshot on `29fd5777`](https://github.com/DigitalSmile/goldberry/actions/runs/48996924759)
passed 33 jobs. The [HTML](https://github.com/DigitalSmile/goldberry/actions/runs/48996924759/job/150704946492)
and [Vector](https://github.com/DigitalSmile/goldberry/actions/runs/48996924759/job/150704937017)
macOS verification jobs never acquired a runner. Both check annotations
reported limited macOS arm64 capacity. Neither job started a step.
Publication skipped. The new workflow keeps each macOS build runner for
artifact download and verification. [ADR-0804](snapshot/adr/0804-macos-verifies-html-and-vector-on-the-build-runner.md)

The [Qodana SARIF report](https://github.com/DigitalSmile/goldberry/actions/runs/48996924732/artifacts/16627095164)
identified two new High findings. `HotReload` now checks for a `Path`
before looking up an event context. `ReloadableSource` compares the message
on the same previous exception it checked for null. The baseline and
severity thresholds are unchanged.

On Linux x64, used Temurin 25.0.5.1, Gradle 9.9.3 and the Linux libraries
from the [four-runner trial](#shared-java-ci-trial). The working tree
included the capture fixes in `58558291`.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
native="$PWD/build/four-runner-check/native"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :core:test --tests 'dev.goldberry.reload.*' :core:spotlessJavaCheck
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.html.libdir="$native/html-natives/linux-x64" \
  -Pgoldberry.vector.libdir="$native/vector-natives/linux-x64" -Pgoldberry.vector.required=true \
  :core:test :core:pmdMain :core:spotlessJavaCheck :core:javadoc \
  :optional:html:testNativesJar --rerun :optional:vector:check \
  :optional:vector:testNativesJar --rerun :build-logic:test --rerun
build/ci-trial-check/actionlint .github/workflows/html.yml .github/workflows/vector.yml
```

For the isolated checkout, copied the Linux x64 artifacts to
`html-native/` and `vector-natives/`, the workflow download destinations.

```sh
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Pgoldberry.html.libdir="$PWD/html-native" \
  -Pgoldberry.vector.libdir="$PWD/vector-natives" -Pgoldberry.vector.required=true \
  -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :core:test --tests 'dev.goldberry.reload.*' :core:spotlessJavaCheck \
  :optional:html:testNativesJar :optional:vector:check :build-logic:test --rerun checkMarkdown
```

The core suite passed 6,367 tests with four desktop popup cases skipped.
All 456 build-logic tests passed, including two workflow tests that
failed on the old matrix. HTML passed three classifier cases. Vector
passed 316 tests and two classifier cases, skipping the sanitizer lane.
Its advisory SpotBugs report listed three warnings in unchanged Vector
code and two unresolved JSpecify annotations. Actionlint 1.7.12 passed.

The isolated checkout passed `checkMarkdown`, 456 build-logic tests,
18 reload tests and the five classifier cases. Vector passed 307 tests,
skipping nine that need the renderer and one sanitizer case. The expanded
workflow steps retained the original JDK, artifact names, target matrix
and Gradle commands. All twelve changed local documentation links resolved.

The pinned Qodana CLI needed its startup endpoint even in air-gapped
mode. The offline IntelliJ IDEA 2026.3.1 inspection compared two JDK 25
modules containing the original and corrected reload sources. It reported
`SuspiciousMethodCalls` at the original line 139 and `DataFlowIssue` at
the original line 121. Both findings were absent from the corrected files.
The full hosted scan and macOS runner allocation remain open.

### December 12 audit

On 2026-12-12, tested the working tree over `5c129ab6` on Linux x64 with
Temurin 25.0.5.1, Gradle 9.9.3 and the installed Linux libraries. Findings
1–4 and 58 cover Markdown task edits, numeric tick search and capture.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :optional:html:test :widgets:test :optional:plot:test
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  :native:libgoldberry:test :optional:camera:test :optional:mic:test
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.litehtml.probe.library="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so" \
  :optional:html:test :build-logic:test --rerun checkMarkdown \
  :native:libgoldberry:spotlessJavaCheck :optional:html:spotlessJavaCheck \
  :optional:camera:spotlessJavaCheck :optional:mic:spotlessJavaCheck \
  :optional:plot:spotlessJavaCheck :widgets:spotlessJavaCheck
```

Before the fix, `:optional:html:test --tests 'dev.goldberry.markdown.TasksTest'`
changed `keep` to ` eep` after U+1D800. The test now checks the exact first
edit and the round trip. The tick test checks coverage and strictly increasing
values near ±3 billion and at adjacent doubles. The first run passed 456 HTML,
3,388 widget and 42 plot tests. Supplying the litehtml probe enabled the 33
skipped HTML cases and all 489 passed.

All 54 camera and 78 microphone tests passed. Fake streams held a read open
during interrupted closure. A failed camera permission query released its
stream once, and changing a listener's buffer left both blocks intact for the
next listener and the pull buffer. The SDL dummy camera test used two borrowed
frames and checked the release order. The native suite passed 827 tests and
skipped 45 platform, display, clipboard, drag, tray and web-view checks.
Physical capture and hot-plug checks remain in
[T-05](#downstream-desktop-verification). The native ABI is unchanged.

All 447 build-logic tests and `checkMarkdown` passed. Spotless identified
line wrapping in two camera test files. After formatting those files, all
six modules passed `spotlessJavaCheck`.

#### Field menus, spelling and analytics consent

On 2026-12-12, tested findings 5–9 over `a8f39aef` with the same Linux x64
JDK, Gradle home and core library as above, Node 22.22.1 and mdBook 0.5.4.

```sh
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  -Pgoldberry.vector.libdir="$PWD/build/ponytail-audit/vector/install/lib" \
  :core:test :widgets:test :example:test :optional:spell:test \
  :core:spotlessJavaCheck :widgets:spotlessJavaCheck :example:spotlessJavaCheck \
  :build-logic:test --rerun checkMarkdown
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
python3 tooling/tools/book/guide_links.py
preview=$(mktemp -d)
cp -R site/. "$preview/"
MDBOOK_OUTPUT__HTML__SITE_URL=/docs/ mdbook build book -d "$preview/docs"
node site/build.mjs "$preview"
```

Before the fix, `:widgets:test --tests '*TextMenuTest'` showed a saved Cut
action overwriting the clipboard after the field became read-only. The
regressions cover Cut and Paste in mounted fields and areas, suggestions
that arrive before and after edits, and a checker that echoes the input
in both exceptions.

The first run caught two Java formatting issues. A concurrent build rewrote
the core JAR during the Showcase tests. All 27 failures were end-of-file
errors while reading a theme or the bundled font. The rebuilt archive passed
`unzip -tq core/build/libs/goldberry-core-2026.4-SNAPSHOT.jar`.

The final run passed 6,338 core, 3,390 widget, 1,107 Showcase, 27 spelling
and 447 build-logic tests. It skipped four popup tests requiring a desktop
driver and one live microphone test. All three Java formatting checks and
`checkMarkdown` passed.

All 30 site and book tests passed. The consent tests use fake pages and
storage to cover failed writes, failed removal, unreadable storage and
withdrawal in another tab. The assembled landing page, privacy page and
guide reference the same script. No live analytics requests or deployment
were needed.

The guide-link checker passed on all ten changed Java files. The full scan
still reports 79 specification-section citations in unchanged Media sources.
See [earlier results](#phase-3-host-native-verification).

#### Single-instance handoff

On 2026-12-12, tested findings 10–13 and 43–45 over `8a54001e` on Linux
x64 with Temurin 25.0.5.1 and Gradle 9.9.3. Used the private Gradle home
and Linux core library from [the first batch](#december-12-audit).

```sh
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :core:test --tests '*SingleInstanceTest' --tests '*OpenTargetsTest' \
  --tests '*OpenUrlTest' :core:spotlessJavaCheck
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :core:test :core:spotlessJavaCheck :core:javadoc :build-logic:test --rerun checkMarkdown
```

Before the fix, `:core:test --tests '*SingleInstanceTest'` reproduced a
child JVM taking the lock, delivery of a truncated argument and a lock
held after failed socket removal. All 19 focused tests passed after the
changes. They cover exact filenames, a missing sender file with a namesake
elsewhere, incomplete and stalled transfers, queued callbacks after close
and both sides of the argument count and UTF-8 size limits.

A separate JDK 25 check ran `Goldberry.launch` in a child JVM with a
different working directory. Both directories held `notes.txt` and
`notes.txt `. The primary received the two sender URIs, including the
encoded trailing space, an unchanged flag and a URL. A name that existed
only in the primary's directory was omitted.

The final run passed 6,346 core tests and 447 build-logic tests. Four SDL
popup tests need a desktop driver. Javadoc, Markdown and the guide-link
check for the six changed Java files passed. Spotless passed after wrapping
lines in the claim and child JVM test. The trailing-space case excludes Windows
and the failed-unlink case uses POSIX. The [desktop checks](#downstream-desktop-verification)
for registered links on macOS remain open.

#### Large inputs and desktop shortcuts

On 2026-12-12, tested findings 14–17 and 71 over `68e456aa` with Temurin
25.0.5.1, Gradle 9.9.3 and the Linux x64 core, Media and litehtml libraries.
Used the same private Gradle home as [the first batch](#december-12-audit).

```sh
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  -Dgoldberry.litehtml.probe.library="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so" \
  :native:libgoldberry:test :widgets:test :optional:html:test :optional:media:test \
  :native:libgoldberry:spotlessJavaCheck :widgets:spotlessJavaCheck \
  :optional:html:spotlessJavaCheck :optional:media:spotlessJavaCheck \
  :core:test --tests '*GlobalShortcutsTest*' :build-logic:test --rerun \
  checkMarkdown :optional:media:javadoc :optional:html:javadoc
```

The paste cases use 200,000 spaces in a ten-character field, tabs and
Unicode line breaks. Subtitle tests read an exact 16 MiB file, reject a
known oversized file before reading and stop an unknown-length file at
the first excess byte. Both failure paths close the source. HTML tests
exercise text and tag queries on 10,000 nested elements and render a
styled paragraph past the limit. A simulated shortcut worker loses its
event connection with a registration queued or completes startup after
the caller was interrupted.

The first paste test used the renderer's thread-confined font on JUnit's
timeout thread. It now drives the mounted field directly. The final reports
show 3,392 widget, 492 HTML, 2,102 Media, 829 native, 14 core shortcut and
447 build-logic tests passed. The 60 Media and 45 native skips require other
platforms, desktop services, codecs, hardware or sanitizer builds. Formatting,
Javadoc, Markdown and guide links in all 11 changed Java files passed.
Live global shortcut checks remain in [T-16](#downstream-desktop-verification).

With the renderer absent, the long-indent regression still ran. The
selected suites passed 68 cases and skipped 116 renderer-dependent cases.
PMD passed in all six modules.

```sh
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :widgets:test --tests '*TextInputTest*' :optional:html:test --tests '*HtmlTest*' \
  --tests '*HtmlAuthorStylesTest*' :optional:math:test --tests '*MathViewTest*' \
  :widgets:pmdMain :native:libgoldberry:pmdMain :optional:html:pmdMain \
  :optional:media:pmdMain :core:pmdMain :optional:math:pmdMain checkMarkdown
```

#### Text input, focus and field validation

On 2026-12-12, tested findings 18–22 and 28 over `f2b5b0d2` on Linux x64
with Temurin 25.0.5.1 and Gradle 9.9.3. Used the private Gradle home and
installed core library from [the first batch](#december-12-audit).

```sh
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :core:test :widgets:test :core:spotlessJavaCheck :widgets:spotlessJavaCheck \
  :core:javadoc :widgets:javadoc :core:pmdMain :widgets:pmdMain \
  :build-logic:test --rerun checkMarkdown
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :core:test --tests '*TextInputActivationTest*' :widgets:test \
  --tests '*TextInputRoutingTest*' --tests '*TextInputTest*' --tests '*TextAreaTest*' \
  --tests '*ListFocusedRowTest*' --tests '*FormTest*' --tests '*BoundMarkupTest*'
```

Before the fix, `TextInputActivationTest`, `TextInputRoutingTest`,
`TextInputTest` and `TextAreaTest` reproduced stale or missing text input
requests. The tests check a focus transfer through all four editor types,
removal of the focused control and toggling read-only mode without a focus
change. Deferred list focus uses the test host's timers to exercise removal,
new navigation and replacement at the same row index.

All 54 focused tests in `BoundMarkupTest`, `TextInputRoutingTest`,
`ListFocusedRowTest` and `FormTest` passed. They include an unbound edit
surviving a reorder, separate value and match bindings, and submission
with empty and populated date and multiple selections.

The full suites passed 6,347 core, 3,400 widget and 447 build-logic tests.
Four SDL popup tests require a desktop driver. After two test formatting
corrections, Spotless, PMD, Javadoc, Markdown and the guide-link check for
all 23 changed Java files passed. Without the renderer, 42 selected tests
passed and 164 skipped. Focus transfer, editability changes, keyed control
reordering and required selections ran in both configurations.

#### Dates, times and option selection

On 2026-12-12, tested [findings 23–27](ponytail-audit.md#progress) over
`8ffdf4cc` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.
Used the private Gradle home from [the first batch](#december-12-audit).

```sh
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :example:test --tests '*BookPicturesTest*' --tests '*ScreenPicturesTest*' \
  -Dgoldberry.golden.update=true :widgets:spotlessJavaCheck :example:spotlessJavaCheck \
  :widgets:javadoc :widgets:pmdMain :example:pmdMain
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :widgets:test --tests '*DateFormatTest*' --tests '*TimeFormatTest*' \
  --tests '*DatePickerTest*' --tests '*TimePickerTest*' \
  --tests '*TimeColumnsTest*' --tests '*SelectTest*'
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :widgets:test :example:test :build-logic:test --rerun checkMarkdown
git diff --name-only -- '*.java' | xargs python3 tooling/tools/book/guide_links.py
node --test 'book/test/*.test.mjs'
```

Before the formatter change the US range showed `1/1/99` at both ends,
`2/29/2000` failed to parse and `24:00` became midnight. All 152
focused widget tests passed with the renderer after the fixes. They cover
Enter and Space on a refused fallback, a rejected or newly disabled first
day, strict default formats, custom resolvers and disabled option labels
and values with free text both on and off. A separate JDK probe round-tripped
five dates and three times in all 1,158 available locales. Without a renderer
96 focused tests passed and 56 that need rendering skipped.

The first Showcase comparison found the two extra year digits in the light
and dark date picker and Forms screen images. Each differed by 585 pixels.
Retook those four images and verified the generated alt text against the
book. All 178 picture tests ran during regeneration. After formatting four
files, Spotless and PMD passed in both modules. Widget Javadoc, the 14 Java
files' guide links and the book lightbox test passed.

With image updates off, the full suites passed 3,411 widget, 1,107 Showcase
and 447 build-logic tests, including all four new image comparisons. One
Showcase test needs a live microphone and skipped. `checkMarkdown` passed.
The audit's 33 completion markers match the six verified batches. The
remaining 95 numbers match the open ranges and all 283 local file references
resolve.

#### Unicode editing and text area scrolling

On 2026-12-12, tested [findings 29–31](ponytail-audit.md#progress) over
`9791566e` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :core:test --tests '*TextEditTest*' --tests '*MarkedEditTest*' --tests '*MarkedEditPropertyTest*' \
  :widgets:test --tests '*TextAreaScrollbarTest*' --tests '*TextAreaTest*' --tests '*TextAreaEditSeamTest*' \
  :core:spotlessJavaCheck :widgets:spotlessJavaCheck :core:javadoc :widgets:javadoc \
  :core:pmdMain :widgets:pmdMain
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  :core:test :widgets:test :build-logic:test --rerun checkMarkdown
git diff --name-only -- '*.java' | xargs python3 tooling/tools/book/guide_links.py
```

Before the fixes, five core cases reproduced a split surrogate, stalled
forward word movement on three emoji and a caret inside a newly joined
flag. Both scrollbar regressions failed. Layout moved the wheel position
from 598.93 back to 653.38 and discarded a thumb drag to the top.

All 64 focused core and 71 widget tests passed with the renderer. Without
it, 69 passed and 66 rendering cases skipped. Tests cover reversed
selections, CRLF, combining marks, flag and emoji word commands, retained
marks, manual scrolling, typing, moving the caret and undo. A separate
probe compared 4,968 offsets with the JDK's character boundaries.

The full suites passed 6,353 core, 3,413 widget and 447 build-logic tests.
Four SDL popup tests skipped because they need a desktop driver. Spotless,
PMD, Javadoc, `checkMarkdown` and the guide-link check on six changed Java
files passed. All 36 completion markers match the seven verified batches
and the remaining 92 numbers match the open ranges.

#### Form values and controls

On 2026-12-12, tested [findings 32–38](ponytail-audit.md#progress) over
`86597262` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :widgets:test --tests '*DateFormatTest*' --tests '*CodeInputTest*' \
  --tests '*TimeColumnsTest*' --tests '*ValidatorTest*' --tests '*SelectTest*' \
  --tests '*KnobTest*' --tests '*DatePickerTest*' --tests '*FormTest*' \
  --tests '*CodeEditTest*' --tests '*TimePickerTest*' --tests '*KnobChainingTest*' \
  --tests '*KnobCircularTest*' :widgets:spotlessJavaCheck :widgets:javadoc :widgets:pmdMain
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  -Pgoldberry.vector.libdir="$PWD/build/ponytail-audit/vector/install/lib" \
  :widgets:test :example:test :build-logic:test --rerun checkMarkdown
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  -Pgoldberry.vector.libdir="$PWD/build/ponytail-audit/vector/install/lib" \
  :example:test --tests '*BookPicturesTest*' -Dgoldberry.golden.update=true
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$PWD/build/ponytail-audit/media/install/lib" \
  -Pgoldberry.vector.libdir="$PWD/build/ponytail-audit/vector/install/lib" \
  :example:test --tests '*BookPicturesTest*' :build-logic:test --rerun checkMarkdown
git diff --name-only -- '*.java' | xargs python3 tooling/tools/book/guide_links.py
node --test 'book/test/*.test.mjs'
```

Eight tests failed before the fixes, covering all seven findings. The
focused run with the renderer passed 288 tests. They check custom separators,
completion after growth, filtering before shrinking, a disappearing time
wheel, direct validator construction, free text and its accessible name,
and wheel steps starting between grid values. A separate JDK probe read
back 8,106 ranges using seven separators in 1,158 locales.

Without a renderer, 182 focused tests passed and 106 rendering cases
skipped. Widget Spotless, Javadoc, PMD and the guide-link check on all
13 changed Java files passed.

All 3,421 widget tests and 447 build-logic tests passed. The first Showcase
run passed 1,105 tests and skipped one that needs a live microphone. Its
two failures were the select pictures. The preview binds `Rivendell` as
free text, and both references still showed the placeholder.

Retook the two select images with the toolkit and checked their alt text.
With updates off, all 158 book picture tests passed. This brings Showcase
to 1,107 passes with one skip across the two runs. The final build-logic
run passed 451 tests, including four added for the separate CI trial.
`checkMarkdown` and the book lightbox test passed. The eight batches account
for all 43 completion markers and the 85 open findings match the tracker.

#### Hosted archives and bytecode weaving

On 2026-12-12, tested [findings 39–42](ponytail-audit.md#progress) over
`a972164e` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3. The plugin
compiles for Java 17. The weaver uses the JDK 25 class-file API.
Copied the [Phase 4 Maven repository](#phase-4-hosted-build-verification)
to `build/audit-fixes/weaving/maven` and replaced its plugin and weaver
with the local builds. TestKit used the existing read-only dependency
cache through `GRADLE_RO_DEP_CACHE`.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
repo="$PWD/build/audit-fixes/weaving/maven"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dmaven.repo.local="$repo" \
  :native:gradle-plugin:publishToMavenLocal :native:weaver:publishToMavenLocal \
  :native:weaver:test :native:gradle-plugin:validatePlugins
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.consumer.repository="$repo" -Pgoldberry.consumer.portableRepository="$repo" \
  -Pgoldberry.consumer.offline=true :native:gradle-plugin:test \
  :widgets:test --tests '*WidgetCatalogTest*' :example:run \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown
git diff --name-only -- '*.java' | xargs python3 tooling/tools/book/guide_links.py
build/ci-trial-check/actionlint .github/workflows/shared-java-trial.yml
```

Before the fixes, the collector rejected 1,032,705 and 1,033,216 byte
executables with valid zero padding. The weaver accepted an interface
factory, an indirectly inherited model and three stale setter cases.
The regressions now check the failure before output, including a successful
write after recompiling the caller. A separate probe verified and extracted
44 Python USTAR archives across all 20 block alignments. The tests also
reject short, partial, excessive and nonzero trailers.

All 115 weaver tests, 73 Gradle plugin tests and nine widget catalogue
tests passed. The opt-in GraalVM counter rebuild was skipped. Plugin
validation and both Javadoc tasks passed. Showcase painted three frames
on the module path with SDL's dummy driver. Running `WeaverMain --models`
twice on a private copy of the Showcase classes changed 17 classes and
then none. Live hosted builds remain in [Phase 4](#phase-4-hosted-build-verification).

All 451 build-logic tests passed, including the four Shared Java CI trial
cases. Actionlint 1.7.12 passed the trial workflow. `checkMarkdown` and
the guide-link check on ten changed Java files passed. The nine audit
batches account for 47 completion markers, leaving 81 open findings.

#### Notifications, subscriptions and dictionary imports

On 2026-12-12, tested [findings 46–49](ponytail-audit.md#progress) over
`abb09325` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :core:test :native:weaver:test :widgets:test :optional:media:test \
  :optional:camera:test :optional:mic:test :example:run \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=dummy
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :core:test --tests '*PropertyTest*' --tests '*SubscriptionTest*' \
  --tests '*WindowFrameListenerTest*' --tests '*FullscreenStateTest*' \
  --tests '*PointerRouterTest*' --tests '*ScalableRastersTest*' \
  --tests '*SpellCheckTest*' --tests '*SpellCheckersTest*' \
  :native:weaver:test --tests '*ModelWeaverTest*' :widgets:test --tests '*CrosshairGroupTest*' \
  :optional:media:test --tests '*PictureViewTest*' \
  :optional:camera:test --tests '*CamerasTest*' --tests '*SyntheticCameraTest*' \
  :optional:mic:test --tests '*MicrophonesTest*' --tests '*RecordingTest*' --tests '*SyntheticSourceTest*' \
  :core:spotlessJavaCheck :widgets:spotlessJavaCheck :optional:media:spotlessJavaCheck \
  :optional:mic:spotlessJavaCheck :optional:camera:spotlessJavaCheck \
  :core:javadoc :widgets:javadoc :optional:media:javadoc :optional:camera:javadoc \
  :optional:mic:javadoc :native:weaver:javadoc :core:pmdMain :widgets:pmdMain \
  :optional:media:pmdMain :optional:camera:pmdMain :optional:mic:pmdMain \
  :build-logic:test --rerun checkMarkdown
git ls-files -mo --exclude-standard -- core native/weaver optional widgets | \
  grep '\.java$' | xargs python3 tooling/tools/book/guide_links.py
```

Before the fixes, 22 focused tests failed across the six modules. Queuing
only field callbacks still let a restyle callback reverse two writes.
The additional woven theme test reproduced that case. With all three
phases queued together, both nested writes and listener snapshots passed.
A separate model woven with each of the previous and current weaver jars
delivered restyle, field value and repaint in order on the updated core.

The full runs passed 6,360 core, 117 weaver, 3,421 widget, 2,103 Media,
54 Camera and 79 Microphone tests. Four SDL popup tests needed a desktop
driver. The 60 Media skips require macOS, Windows, Vulkan Video or the
sanitizer lane. Showcase presented three frames on the module path with
the dummy driver.

Without the core native library, 218 focused tests passed and 20 skipped
for rendering, window, audio or image decoding support. All 450 build-logic
tests, Spotless, PMD, Javadoc, `checkMarkdown` and the guide-link scan of 39
changed Java files passed. The ten verified batches account for all 51
completion markers. The remaining 77 numbers match the open ranges.

#### Hot reload and drag offers

On 2026-12-12, tested [findings 50–54 and 119](ponytail-audit.md#progress)
over `55f11550` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$media" \
  -Pgoldberry.vector.libdir="$vector" :core:test :example:test \
  :core:spotlessJavaCheck :core:pmdMain :core:javadoc
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :core:test --tests 'dev.goldberry.reload.*' --tests '*DragOut*' \
  --tests '*DragOfferTest' --tests '*OfferedDataTest' --tests '*DragDataTest' \
  :core:spotlessJavaCheck :build-logic:test --rerun checkMarkdown
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$media" \
  -Pgoldberry.vector.libdir="$vector" :example:run -Pgoldberry.example.frames=3 \
  -Dgoldberry.backend.videoDriver=dummy checkMarkdown
git ls-files -mo --exclude-standard -- core | grep '\.java$' | \
  xargs python3 tooling/tools/book/guide_links.py
```

The undo test reproduced the stale parse error. A separate JVM counted
`/proc/self/fd` after one and nine failed watcher starts. The original
count rose from 13 to 37. The fixed count stayed at 10. With a sibling
log written every 25 ms, a replacement stylesheet originally reached
the callback only after logging stopped. It now arrives during the writes.
Unit tests also cover a later directory failing registration, event
overflow, replacement by rename and delivery through the supplied executor.
A watch service that threw on close preserved the registration exception
and attached the close error as a suppressed exception.

Against the original drag adapter, two of nine adapter tests failed.
The file list included a second PNG and the custom UTF-8 alias returned
no bytes. Both passed after the fix. In separate JVMs with private
temporary directories, a throwing supplier and a 64 KiB image write
under `ulimit -f 16` with `SIGXFSZ` ignored originally left an empty file
and a 16 KiB partial file. Both checks now leave the directory empty
and return the original offer.

The core suite passed 6,366 tests and skipped four SDL popup tests
requiring a desktop driver. Showcase passed 1,107 tests including the
drag card and skipped one live microphone case. The module-path launch
painted three CPU frames with the dummy driver and shut down cleanly.
Without the native library, 57 focused tests passed and 17 window and
router tests skipped.
All 454 build-logic tests, Spotless, PMD, Javadoc, `checkMarkdown` and the
guide-link scan of seven changed Java files passed.
The eleven batches account for all 57 completion markers. The
remaining 71 numbers match the open ranges. The
[live desktop checks](#native-drag-out-checks) and other operating systems
remain open.

#### HTTP ranges and forward-only WAV

On 2026-12-12, tested [findings 55–57](ponytail-audit.md#progress) over
`05d26328` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :optional:media:test --tests '*HttpIOTest*' --tests '*WavContainerTest*' \
  --tests '*ByteReaderTest*' --tests '*ContainersTest*' :optional:media:spotlessJavaCheck
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  :optional:media:check :optional:media:spotlessJavaCheck :optional:media:pmdMain :optional:media:javadoc
export XDG_RUNTIME_DIR="$(mktemp -d)"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
export VK_ICD_FILENAMES="$VK_DRIVER_FILES"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  -Dgoldberry.gpu.videoDriver=offscreen -Dgoldberry.gpu.required=true \
  :optional:media:gpuTest --rerun :build-logic:test --rerun checkMarkdown
GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true \
  ./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  -Dgoldberry.gpu.videoDriver=offscreen -Dgoldberry.gpu.required=true \
  :optional:media:gpuTest --rerun checkMarkdown
git ls-files -mo --exclude-standard -- optional/media | grep '\.java$' | \
  xargs python3 tooling/tools/book/guide_links.py
```

Seven regression cases failed before the fixes. With reconnects disabled,
the loopback server now delivers eight bytes in two complete responses.
A known total takes two requests. An unknown total takes one more to
confirm the end with `416`. A short body still fails. The WAV tests check
1,024-byte reads, both unset sizes, a partial final frame, padded metadata
and format extensions, a short format chunk and truncated declared audio.
An additional JDK 25 probe checked packet bytes, timestamps, frame counts
and end of stream for 180 combinations of source and WAV properties.

All 64 focused tests passed without the core native library. The first
format check flagged three line wraps in the new WAV test. Spotless
passed after those corrections. The guide-link scan passed for all seven
changed Java files.

The full Media check passed. The main suite passed 2,116 tests with
60 skips for other platforms, Vulkan Video and sanitizers. The suite
without the GPU module passed 1,350 with 77 skips, including the GPU
interfaces and export checks covered by the main suite. Both native
classifier tests passed. PMD and Javadoc passed. The advisory SpotBugs
report listed 46 warnings outside the changed classes and could not
resolve two JSpecify annotations.

The default environment supplied no graphics device for the check task.
With offscreen lavapipe, nine Media GPU tests passed and ten reproduced
the [known three-level colour difference](#local-gpu-and-media-verification)
with default sampling. Compiling `HttpIO`, `ByteReader` and `WavContainer`
from `05d26328` into a separate directory and placing it first on the
`GpuTestLauncher` class path produced identical deltas and failures.
The reference sampler passed all 19 tests. No physical GPU or external
media service was used. All 454 build-logic tests and `checkMarkdown`
passed. The twelve audit batches account for 60 completed findings
and 68 open.

#### Captions, capture notifications and decoder seeking

On 2026-12-12, tested [findings 59–64](ponytail-audit.md#progress) over
`29fd5777` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3. The
lavapipe run uses the [reference filter](#media-gpu-parity-on-linux).

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
export XDG_RUNTIME_DIR="$(mktemp -d)"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
export VK_ICD_FILENAMES="$VK_DRIVER_FILES"
export GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  :optional:media:test --tests '*SubtitlePlaybackTest*' --tests '*SubtitleTimelineTest*' \
  --tests '*SubtitlesTest*' --tests '*FfmpegCli*' \
  :optional:camera:test :optional:mic:test :optional:media:spotlessJavaCheck \
  :optional:camera:javadoc :optional:mic:javadoc :optional:camera:pmdMain :optional:mic:pmdMain
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  -Dgoldberry.gpu.videoDriver=offscreen -Dgoldberry.gpu.required=true \
  :optional:media:check :optional:media:gpuTest --rerun :optional:media:javadoc \
  :optional:media:pmdMain :optional:media:spotlessJavaCheck \
  :optional:mic:test :optional:camera:test :optional:mic:spotlessJavaCheck \
  :optional:camera:spotlessJavaCheck :optional:mic:javadoc :optional:camera:javadoc \
  :optional:mic:pmdMain :optional:camera:pmdMain
unset VK_DRIVER_FILES VK_ICD_FILENAMES
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.media.required=true \
  -Dgoldberry.gpu.videoDriver=offscreen -Dgoldberry.gpu.required=true \
  :optional:media:check :optional:media:gpuTest --rerun :optional:media:javadoc \
  :optional:media:pmdMain :optional:media:spotlessJavaCheck :build-logic:test --rerun checkMarkdown
git ls-files -mo --exclude-standard -- optional/camera optional/mic optional/media | \
  grep '\.java$' | xargs python3 tooling/tools/book/guide_links.py
```

Holding the first video packet at byte 2,048 reproduced both stale
subtitle choices. After release, the original player enabled the queued
track over a hide request and over a loaded file. The timeline tests also
finish an old packet after replacement and after reselecting the same track.
Parser tests reproduced both timestamp overflows and comment text showing
as a cue. The FFmpeg pipe test reproduced the previous 250 ms timestamp
and a new process ending without a frame being treated as successful.

Synthetic camera and microphone tests reproduced the reversed status
order during a close, a concurrent close and a resume. A separate JDK 25
probe delivered 10,000 nested transitions in order on each source.
All 63 focused Media tests, 56 Camera tests and 80 Microphone tests passed.
The first Media format check reported two line wraps in the timeline and
its test. The guide-link scan passed on 14 changed Java files.

With lavapipe, the main Media suite passed 2,103 tests with 81 skips.
Without the GPU module, 1,337 passed and 98 skipped. Both classifier
tests and all 19 offscreen GPU tests passed. SpotBugs flagged the
volatile increment of the subtitle revision. Reads and writes now share
the timeline lock. The advisory report returned to 46 warnings outside
the changed classes and could not resolve two JSpecify annotations.

With the host Vulkan drivers available, 2,124 Media tests passed with
60 skips. The suite without the GPU module passed 1,358 with 77 skips.
The skips require other platforms, unavailable Vulkan Video features
or sanitizers. The latter suite also omits GPU interface and export checks
covered by the main suite. Both classifier tests and all 19 offscreen
GPU tests passed again.

Spotless, PMD, Javadoc, all 454 build-logic tests, `checkMarkdown`
and 30 local links in the documentation changes passed. All 66 completion
markers match the thirteen verified batches. The remaining 62 findings
match the open ranges. Physical capture devices, other operating systems
and the sanitizer lane were outside this run.

#### Synthetic capture and time conversion

On 2026-12-12, tested [findings 65–69](ponytail-audit.md#progress) over
`7b420dff` on Linux x64 with Temurin 25.0.5.1 and Gradle 9.9.3.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :optional:mic:test --tests '*SampleFormatTest*' --tests '*SyntheticSourceTest*' \
  --tests '*RecordingSpecTest*' :optional:camera:test --tests '*SyntheticCameraTest*' \
  :optional:camera:spotlessJavaCheck :optional:mic:spotlessJavaCheck
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$media" \
  -Pgoldberry.vector.libdir="$vector" :optional:camera:check :optional:mic:check \
  :optional:camera:javadoc :optional:mic:javadoc :example:test \
  --tests 'dev.goldberry.example.capture.*' --tests '*CameraCardTest*' \
  --tests '*MicrophoneCardTest*' --tests '*UiSoundCoexistenceTest*'
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown
git ls-files -mo --exclude-standard -- optional/camera optional/mic | \
  grep '\.java$' | xargs python3 tooling/tools/book/guide_links.py
```

The original code failed five camera cases in an isolated JUnit run and
six microphone cases under Gradle. The 30 focused tests passed without
the renderer. They cover stopping from the first picture callback, exact
30, 60 and 30,000/1,001 fps boundaries, split 44.1 kHz steps, block
timestamps, invalid durations and long conversions. Spotless caught one
line wrap in `RecordingSpecTest`, corrected before the full checks.

A separate JDK 25 probe used seed 65 and `BigInteger` arithmetic to
check 80,040 signed conversion inputs, 24,000 microphone advances and
7,000 camera advances. Counts and timestamps matched at each step.

The full checks passed 62 Camera and 87 Microphone tests. All 39 selected
Showcase tests passed, including the capture cards and clip recorders.
Spotless, PMD, Javadoc and the guide-link scan of eight Java files passed.
Each module's advisory SpotBugs report listed three warnings about the
existing use of public objects as locks and could not resolve two JSpecify
annotations. The runs used synthetic sources, SDL's dummy camera and disk
audio. Physical devices and other operating systems remain unchecked.

All 454 build-logic tests, `checkMarkdown` and the 19 local links in the
documentation changes passed. The fourteen verified batches account for
all 71 completion markers. The remaining 57 findings match the open ranges.

#### GPU transfers and native desktop services

On 2026-12-12, tested [findings 70 and 72–76](ponytail-audit.md#progress)
over `b8a88193` on Linux x64 with Temurin 25.0.5.1, Gradle 9.9.3 and
offscreen lavapipe. The changes use the existing SDL bindings.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
export XDG_RUNTIME_DIR="$(mktemp -d)"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
SDL_VIDEO_DRIVER=dummy ./gradlew --offline --no-daemon --no-build-cache \
  --max-workers=4 --continue -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library="$corelib" -Dgoldberry.native.required=true \
  :native:libgoldberry:test --rerun --tests '*SdlClipboard*Test*' \
  --tests '*SdlTray*Test*' --tests '*ClassifierJarTest*' --tests '*NativeLibraryTest*'
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$media" \
  -Pgoldberry.vector.libdir="$vector" -Pgoldberry.gpu.videoDriver=offscreen \
  -Pgoldberry.gpu.required=true :native:libgoldberry:check :core:check \
  :optional:gpu:check :native:libgoldberry:javadoc :core:javadoc :optional:gpu:javadoc \
  :native:libgoldberry:gpuTest --rerun :optional:gpu:gpuTest --rerun \
  :example:gpuTest --rerun -x :build-logic:test
GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true \
  ./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.media.libdir="$media" \
  -Pgoldberry.vector.libdir="$vector" -Pgoldberry.gpu.videoDriver=offscreen \
  -Pgoldberry.gpu.required=true :native:libgoldberry:check :core:check \
  :optional:gpu:check :optional:media:gpuTest --rerun :example:run \
  -Pgoldberry.example.frames=3 -Dgoldberry.backend.videoDriver=offscreen \
  checkMarkdown -x :build-logic:test
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library=/nonexistent/libgoldberry.so \
  :native:libgoldberry:test --tests '*ClassifierJarTest*' --tests '*NativeLibraryTest*' \
  --tests '*SdlClipboardOfferTest*' --tests '*SdlTrayFailureTest*' \
  :optional:gpu:test --tests '*MappedRasterTest*' \
  :core:test --tests '*WindowDamageTest*' --tests '*DetachedFrameTest*'
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown
git ls-files -mo --exclude-standard -- core native/libgoldberry optional/gpu | \
  grep '\.java$' | xargs python3 tooling/tools/book/guide_links.py
```

Before the fix, the native upload test accepted a mapped transfer buffer
and all three raster layouts left the old view readable. Tests now check
the unmap before recording, expired views, fence ordering, retained pixels
and partial repaint. The native test accepts a four-byte pixel at offset
4 and rejects it at offset 1. The public API also checks the padded case.

The dummy video driver passed 38 focused tests, including all 12 clipboard
round trips. Six tests need a live notification area. The clipboard failure
test checks the arena's lifetime directly. A temporary classifier exercises
the library override with missing, malformed and existing paths. Both tray
tests failed on the original revision and passed using simulated SDL calls.
They cover a throwing handler and a refused second insertion followed by
a successful retry.

The native, Core and GPU suites passed 833, 6,367 and 277 tests respectively.
The 49 skips need platform-specific desktop services, displays or WebView.
With an explicitly missing native library, 24 focused tests passed and
eight skipped the SDL or renderer checks they require.
Spotless passed after correcting line wraps and import order. PMD, Javadoc
and all 23 Java guide-link checks passed. SpotBugs reported existing Core
warnings outside the changed classes and unresolved JSpecify annotations.

The first full check omitted the video driver and six backend tests failed
at SDL startup. With `offscreen`, the native and optional GPU lanes passed
40 and 186 tests. The remaining cases require X11, macOS or texture format
support. The Media GPU lane passed all 19 with the reference sampler.
The module-path Showcase launch painted three frames in place on Vulkan.
Metal, Direct3D 12, physical GPUs and a live desktop tray remain unchecked.

**Showcase reference.** Eight of nine Showcase GPU tests passed with the
checked-in images. The reader rejects PNG filter 1 in `gallery-gpu-drawn.png`.
In a temporary copy, writing all 1,080,000 identical pixels with the test
harness's unfiltered PNG writer exposed an existing 1,870-pixel difference.
Compiling the twelve original production files from `b8a88193` and putting
them first on the same test class path produced a byte-identical render to
the patched one (SHA-256 `c430c95e6a38100ed1511e773dfe45dd19f995d0ea99b0d4a3a2c460bf8fd62a`).
All nine tests passed against that original render in isolation. The
repository image stayed unchanged in that run. See the later
[reference comparison and replacement](#audit-fixes).

**Build logic and Markdown.** The shared tree had four failures in
`SharedJavaWorkflowTest` because a separate staged edit removes the trial
workflow. The Markdown check flagged a trailing blank line in the staged
`docs/gradle-plugin-building-plan.md`. In a temporary archive of `b8a88193`
with just the audit changes applied, all 456 build-logic tests and
`checkMarkdown` passed. All 25 added local links resolved. The fifteen
batches account for 77 completion markers and 51 open findings.

#### Window ownership, resizes, clipboard and directions

On 2026-12-12, tested [findings 77–82](ponytail-audit.md#progress) over
`50a7e828` on Linux x64 with Temurin 25.0.5.1, Gradle 9.9.3, SDL's dummy
video driver for ownership tests and offscreen lavapipe for GPU tests.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
export XDG_RUNTIME_DIR="$(mktemp -d)"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true :core:test --tests '*HeadlessBackendTest*' \
  --tests '*HeadlessPopupTest*' --tests '*HeadlessClipboardTest*' \
  --tests '*Sdl3PopupTest*' --tests '*MinimumSizeTest*' --tests '*WindowResizeTest*' \
  --tests '*WindowPlacementTest*' --tests '*SecondWindowTest*' \
  --tests '*PopupLifecycleTest*' --tests '*PopupShadowTest*' \
  :optional:gpu:test --tests '*RayTraceValuesTest*' \
  :core:spotlessJavaCheck :optional:gpu:spotlessJavaCheck
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Dgoldberry.native.required=true -Pgoldberry.gpu.videoDriver=offscreen \
  -Pgoldberry.gpu.required=true :core:check :optional:gpu:check \
  :core:javadoc :optional:gpu:javadoc :optional:gpu:gpuTest --rerun -x :build-logic:test
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true :build-logic:test --rerun checkMarkdown
git ls-files -mo --exclude-standard -- core optional/gpu | grep '\.java$' | \
  xargs python3 tooling/tools/book/guide_links.py
```

The first five changed test classes produced eight failures against the
original Core and GPU jars in a standalone JUnit run. The focused Gradle
run passed 125 Core and 33 GPU tests. Four SDL popup cases need a window
system. With `goldberry.native.library` pointing at a missing file the
standalone run passed 99 tests and skipped the SDL popup class.

Two sessions exercised foreign owners and parents. A rejected parent
preserved the existing modal relationship. Headless windows and popups
reported each queued size at 150% scale, including a simulated drag.
Clipboard tests checked refusal, listener counts and ordered offers
containing a null entry. Direction tests included the smallest positive
float, the largest finite float and a diagonal whose length exceeds the
range of a float. Spotless required a wrapped callback and `var _` for the
unused record component. Both were corrected.

The full checks passed 6,374 Core and 278 GPU tests, plus 186 offscreen
GPU cases with one texture capability skip. Spotless, PMD, Javadoc and
the guide-link scan of 13 Java files passed. The advisory SpotBugs report
kept 76 Core warnings and could not resolve two JSpecify annotations.
The nine Showcase GPU tests passed using `GpuTestLauncher` in a temporary
working directory with the [previously verified gallery render](#gpu-transfers-and-native-desktop-services).
The checked-in gallery reference remains unchanged. Physical displays,
hardware GPUs, macOS and Windows remain unchecked.

The [unrelated staged workflow and plan](#gpu-transfers-and-native-desktop-services)
were excluded from the isolated documentation run. All 456 build-logic
tests and `checkMarkdown` passed there. All 22 local links in the changes
resolved. The sixteen batches match all 83 completion markers and the
45 remaining findings.

#### Remaining December 12 audit findings

On 2026-12-12, checked [findings 83–118 and 120–128](ponytail-audit.md#progress)
over `cbd577aa` on Linux x64 with Temurin 25.0.5.1, Gradle 9.9.3, the
existing Linux core library and the audit's Media and Vector builds.
The GPU runs use SDL offscreen and lavapipe.

| Findings | Evidence |
|---|---|
| 83–90, 107–109, 126 | Chart tests check decimal precision, both Berlin offsets, crosshair ownership, the plotted interval and nearest-point ties. List tests cover section boundaries and height corrections. Plot tests exercise bin edges and signed zero. |
| 91–101, 103, 128 | Parser tests exercise raw HTML, bounded character references, malformed SVG text, KDL continuations and escapes, exact plural cases, fraction digits and integer limits. Image tests cover Unicode paths, Windows directories and overflow. |
| 102, 104–106, 110–111, 120–121 | A virtual clock reaches the last nanosecond. A blocked renderer coalesces 100 resizes and retains separate draws. Tests check cache limits, overlapping live cues, queued spelling, SDL waits, arrival listeners and rejected action replacements. |
| 112–118, 125, 127 | Tests inject capture replacement, extraction, module read and binding failures. A sentinel note survives export. Tests cover cookie cancellation, submission after refused GPU cancellation, shader resource errors and shared model writers. |
| 122–124 | `FormSamplesTest` compiles the staged guide samples, checks the dictionary Javadoc and mounts both forms. `SpellCheckersTest` checks direct dictionary lookup. |

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
export GRADLE_USER_HOME="$PWD/build/audit-fixes/gradle"
export XDG_RUNTIME_DIR="$(mktemp -d)"
export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
media="$PWD/build/ponytail-audit/media/install/lib"
vector="$PWD/build/ponytail-audit/vector/install/lib"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  test -x :build-logic:test checkLicenses -Pgoldberry.gpu.videoDriver=offscreen \
  -Pgoldberry.gpu.required=true :native:libgoldberry:gpuTest :optional:gpu:gpuTest \
  spotlessJavaCheck :core:javadoc :native:libgoldberry:javadoc :native:weaver:javadoc \
  :optional:gpu:javadoc :optional:media:javadoc :optional:plot:javadoc \
  :optional:html:javadoc :optional:vector:javadoc :widgets:javadoc pmdMain \
  :common:test --rerun :tooling:assets:test --rerun :native:gradle-plugin:test --rerun \
  :native:libgoldberry:test --rerun :native:libgoldberry:gpuTest --rerun
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$media" -Pgoldberry.vector.libdir="$vector" \
  :example:run -Pgoldberry.example.screen=charts -Pgoldberry.example.frames=3 \
  -Dgoldberry.backend.videoDriver=dummy -x :build-logic:test
node --test book/test/*.test.mjs
git ls-files -mo --exclude-standard -- core native widgets optional example | \
  grep '\.java$' | grep -v '/vector/SvgText.java$' | xargs python3 tooling/tools/book/guide_links.py
git diff --check
```

The 18 ordinary suites reported 15,505 passed, 177 skipped and zero
failures. Skips cover other platforms, live desktop, web view, microphone,
HTML engine, hardware decode, sanitizer and plugin integration cases.
The dedicated GPU runs passed 40 native binding and 186 GPU module tests.
The native launcher reported one skipped test, six aborted tests and
one aborted container. The GPU module had one capability skip.
Physical GPUs and capture devices, other operating systems and hosted CI
remain unchecked.

The first full run exposed a null default passed to `ScopedValue.orElse`.
An unbound painter now checks `isBound()` first. All 21 focused image
tests passed after the fix. The soft-axis and Showcase chart goldens now
show exact quarter steps and half steps. The two PNG references and both
test-pinned guide screenshots came from the renderer's actual output.
Goldberry's lossless WebP encoder wrote the screenshots.

The final Gradle run passed Spotless, main-source PMD, Javadoc and
the 29-component licence check. The module-path Showcase launch on the
Charts screen painted three CPU frames with SDL's dummy video driver.
The chart and spelling files compiled
cleanly once concurrent edits had finished. Spotless wrapped a raster
assertion. PMD used the running JDK 25 platform for its auxiliary
classpath.

A standalone JUnit run with `-Dgoldberry.native.library=/nonexistent/libgoldberry.so`
passed 41 tests. The other 70 cases needed SDL or the renderer. The book
Node test and the guide-link scan of 89 Java files passed.

The shared checkout still has four `SharedJavaWorkflowTest` failures
from a previously staged deletion of the trial workflow. `checkMarkdown`
flagged the unrelated staged `docs/gradle-plugin-building-plan.md`.
In a temporary archive of `cbd577aa` with only the audit edits applied,
all 456 build-logic tests and the Markdown check passed. The progress
table accounts for each of the 128 completion markers once. All 110
relative links on added lines resolved.

```sh
copy="$(mktemp -d build/audit-fixes/final-docs.XXXXXX)"
git archive cbd577aa | tar -x -C "$copy"
git diff --binary cbd577aa -- book core docs/snapshot docs/status.md docs/verification.md \
  docs/TODO.md docs/ponytail-audit.md example native optional widgets | \
  git apply --no-index --directory="$copy"
git ls-files -o --exclude-standard -- docs/snapshot example optional | \
  rsync -a --files-from=- . "$copy/"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -p "$copy" :build-logic:test --rerun checkMarkdown
```

### Verification documentation consolidation

On 2026-12-06, all 441 build-logic tests passed on JDK 25 with
`:build-logic:test --rerun -Pgoldberry.skipNative=true`. `checkMarkdown`, all
23 book and site Node tests, and the mdBook build passed. The local link
check resolved 264 references to and within this file.

### Engine-backed HTML probe

The standalone CMake target builds litehtml v0.10 from a pinned archive. Its
private bridge runs the single-fixture test and compares two drawing
transports. The host supplies bundled-font metrics, an offline stylesheet
and a named checker image. Goldberry replays the drawings through its font,
gradient and layer APIs.

On Linux x64, the 256×192 fixture passed its callback and pixel checks for
text, an image, a solid border, a three-stop linear gradient and two nested
rounded clips. Separate pixel checks test each rounded cutout and the
protected border. All 440 HTML tests and 11 repository documentation checks
passed on JDK 25. Spotless and Markdown checks passed. Renderer-dependent
probe tests skip when the renderer or the opt-in library is absent.
[Probe runbook](../tooling/tools/litehtml-probe/README.md) ·
[Paint decision](snapshot/adr/0776-html-engine-layout-can-use-the-existing-paint-surface.md)

#### Batch benchmark

The 12-section offline report renders at 800×840 and resizes the same parsed
document to 480×960. Tests compared every pixel at both sizes. They also
verified the media-query badge changed on resize and the stylesheet loaded
once per document.

Each of two single-worker runs on Linux x64 and an Intel Core i7-4790K used
Temurin 25.0.5.1, eight warmup pairs and 24 measured pairs with alternating
transport order. Total time includes layout, paint delivery and raster
replay, including the offscreen target. The first frame includes parsing.
Timing ends before the pixel readback. Allocations cover the Java heap on
the benchmark thread.

| Run and frame | Per-command median | Batched median | Per-command allocated bytes | Batched allocated bytes |
|---|---:|---:|---:|---:|
| 1 · First render | 38.861 ms | 40.117 ms | 9,109,120 | 9,095,456 |
| 1 · Retained resize | 19.083 ms | 18.790 ms | 3,385,176 | 3,373,872 |
| 2 · First render | 38.503 ms | 38.299 ms | 8,977,864 | 8,964,200 |
| 2 · Retained resize | 18.497 ms | 17.820 ms | 3,253,832 | 3,242,528 |

Batching delivered 339 first-frame paint rows and 281 resize rows with one
crossing each. Framing raised the paint payloads from 10,938 to 12,300 bytes
and from 9,059 to 10,189 bytes. Both modes made 1,835 synchronous lookups on
first render and 1,819 on resize. Paint delivery took less time with batching
in both runs. First-render total medians changed direction between runs.
Resize took 0.3 to 0.7 ms less, and Java allocation fell by 13,664 first-frame
bytes and 11,304 resize bytes per frame in both runs.

[Batch benchmark runbook](../tooling/tools/litehtml-probe/README.md#compare-drawing-transports)

#### Text width profile

The probe keeps completed width measurements in a bounded document-local
memo. It retains up to 4,096 entries and 512 KiB of UTF-8 key text. The
operations report, mixed-language article and invoice all had exact pixel
parity with uncached rendering at 800×840 and 480×960. The article changes
heading size at the narrow viewport and measures new widths there. Tests
also verified a cold memo for a new document and host lookup after the
entry limit. The native trace exercised the key-byte limit.

A single-worker Linux x64 run on the Core i7-4790K used Temurin 25.0.5.1,
eight warmup pairs and 24 measured pairs per document. Both modes batched
paint, and the benchmark alternated their order. The table shows uncached
to memoized results. Times and Java heap bytes are medians. Before-draw
time includes parsing on first render.

| Document and phase | Host width requests | Before draw (ms) | Total frame (ms) | Java heap bytes |
|---|---:|---:|---:|---:|
| Operations report · First render | 1,819 → 386 | 23.667 → 20.744 | 39.466 → 36.044 | 8,917,712 → 6,985,256 |
| Operations report · Resize | 1,816 → 0 | 7.171 → 2.332 | 17.911 → 13.147 | 3,196,376 → 629,480 |
| Mixed-language article · First render | 870 → 301 | 23.111 → 21.417 | 31.229 → 29.064 | 9,388,632 → 8,634,256 |
| Mixed-language article · Resize | 867 → 24 | 8.081 → 5.565 | 14.437 → 11.546 | 3,706,568 → 2,491,448 |
| Invoice · First render | 762 → 217 | 35.237 → 33.823 | 40.309 → 39.012 | 14,632,584 → 13,911,000 |
| Invoice · Resize | 754 → 0 | 4.089 → 1.703 | 8.096 → 5.501 | 1,544,424 → 487,936 |

The three memos retained 1,165 to 2,483 bytes of key text after resize.
Java heap figures describe allocations on the benchmark thread. All 445
HTML tests, 11 repository documentation checks, Spotless and Markdown checks
passed on JDK 25. [Width benchmark runbook](../tooling/tools/litehtml-probe/README.md#profile-text-width-lookups)

#### Links and semantics after resize

The incident handoff fixture resizes a retained document from 640×300 to
320×400. Litehtml can replace its render tree during responsive layout, so
the probe indexes the live render items after each layout. It walks the
DOM separately to emit stable semantic order and correlates each link with
its current rendered fragments.

With Goldberry's Linux renderer and JDK 25, the primary link occupied one
wide-frame region and two narrow-frame regions. The pixel test checked ink
against those regions. Actual litehtml clicks activated both fragments and
the fragment-destination link. The gap between fragments and the stale
wide-frame point missed. The host received both original destinations.
Landmark and heading order, heading levels, the explicit link label, and
the text-derived link name stayed consistent. The hidden link was omitted
and CSS loaded once. [Interaction probe](../tooling/tools/litehtml-probe/README.md#check-links-after-resize)

All 446 HTML tests and 11 repository documentation checks passed. Benchmark
sources compiled, and Spotless and Markdown checks passed. With the renderer
absent, the wire test passed and the eight renderer cases skipped.

#### Keyboard focus projection

One Goldberry offscreen session projects the retained fixture's named
landmark, headings and links into the toolkit's semantics tree. It reports
one focusable element per logical link. Tab and Shift+Tab follow document
order, and Enter sends the original link destinations to the host. Swapping
the wide snapshot for the narrow one preserves the focused element and
updates its presentation bounds to the wrapped fragments.
[Keyboard probe](../tooling/tools/litehtml-probe/README.md#check-keyboard-focus-and-the-semantics-tree)

All 447 HTML tests and 11 repository documentation checks passed on JDK 25.
Benchmark sources compiled, and Spotless and Markdown checks passed. With
the renderer absent, the wire test passed and nine renderer cases skipped.

#### Linux x64 classifier rehearsal

The local classifier jar carries the probe at
`dev/goldberry/html/natives/linux-x64/libgoldberry_litehtml_probe.so` and
includes the litehtml and Gumbo licence texts. A JDK 25 named consumer ran
with the current Goldberry HTML and Core Java jars on the module path. It
parsed ordinary HTML and loaded the adapter through the separate classpath
classifier, using real bundled-font metrics for the native callback probe.
A fresh launch without the classifier still parsed ordinary HTML and
reported which classifier to add. An isolated Gradle build resolved the
jar through `dev.goldberry:goldberry-html-probe:0-local:natives-linux-x64`
in a local Maven directory.
[Classifier rehearsal runbook](../tooling/tools/litehtml-probe/README.md#rehearse-the-platform-classifier)

#### Retained application view

The named rehearsal application opens a real Goldberry window with the
offline incident handoff fixture. A virtual worker owns the native document
and publishes the finished raster and matching interaction snapshot. Size
requests coalesce while a layout is running. Stable link IDs keep keyboard
targets connected to the wrapped fragments. The first rehearsal dispatched
clicks using each fragment's bounds.

On Linux x64 and JDK 25, the view painted three frames at 640×300. A separate
window resize run presented the same retained document at 320×400 with two
playbook fragments and keyboard focus available in both layouts. The adapter
test also laid out wide → narrow → wide, compared the restored pixels and
checked close behavior. A separate offscreen check activated links with Enter
and with clicks inside both fragments. The gap and stale wide point missed.
All 448 HTML tests, 11 repository documentation checks, Spotless and
Markdown checks passed. Benchmark sources compiled.
[View rehearsal](../tooling/tools/litehtml-probe/README.md#open-the-retained-document-view)

The classifier consumer also built and ran with GraalVM Community
25.4.4.1.1 on Linux x64. The executable loaded the embedded classifier and
completed the litehtml font callback check against the installed core
renderer. The retained view built with the same GraalVM and painted three
frames on the dummy driver, ending at 320×400 after the resize check. The
view image embeds the classifier and the HTML and CSS fixture.
[Native Image runbook](../tooling/tools/litehtml-probe/README.md#run-the-classifier-consumer-as-a-native-executable)

#### Document semantic identities

The retained probe indexes semantic nodes from the parsed document before
layout. Generated IDs stay stable when a narrower viewport hides an earlier
node. The projection preserves nested landmarks, headings and links in
document order and can paint a page without semantic nodes. Link keyboard
targets keep their identity when their fragments move. Pointer coordinates
remain relative to the raster through nested landmarks.

On JDK 25, all 452 HTML tests and 441 build-logic tests passed. Benchmark
sources compiled, and Spotless and Markdown checks passed. With the
renderer absent, the wire test passed and 14 renderer cases skipped.
[View proposal](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md)

#### Platform classifier rehearsal

The private classifier script packages the adapter for the host target. On
Linux x64 with JDK 25, the named consumer exercised the font callbacks, an
empty class path produced the target-specific dependency hint, and the
retained view passed its resize check. The rebuilt GraalVM 25 Native Image
also presented the narrow 320×400 layout. Target runs on Linux AArch64,
macOS AArch64 and Windows x64 remain open.
[Classifier runbook](../tooling/tools/litehtml-probe/README.md#rehearse-the-platform-classifier)

#### Mounted document pane

The private `HtmlLayoutView` gets its viewport from the containing pane.
Its mounted state keeps one layout in flight and coalesces pending requests
on the UI thread. A virtual worker retains the parsed document and closes
it on replacement or unmount. An accepted snapshot delivers the raster,
semantics and link regions together. A replacement gets new semantic IDs.

On Linux x64, the named JVM and GraalVM 25 Native Image rehearsals reflowed
the incident handoff pane from 640×300 to 320×400 in a fixed 800×480 window.
The playbook link stayed focusable and wrapped into two fragments. A
frame-limited JVM run closed while the first layout was loading.

The offscreen tests held pending deliveries to verify resize coalescing,
focus retention, document replacement and unmount. All 454 HTML tests and
441 build-logic tests passed on JDK 25. Benchmark sources compiled, and
Spotless and Markdown checks passed. With the renderer absent, the wire
test passed and 16 renderer cases skipped.
[Pane runbook](../tooling/tools/litehtml-probe/README.md#open-the-retained-document-view) ·
[View proposal](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md)

#### Pointer hits and private limits

The mounted pane asks litehtml for the topmost element at a click on the
retained worker. A non-link overlay blocks the link beneath it, and an
overlapping link receives its own original destination. Rectangular overflow
clips link focus fragments as well as native pointer hits. A pointer can
activate an `aria-hidden` anchor. The UI discards answers for a superseded
snapshot.

The report, mixed-language article and invoice passed responsive and restored
raster checks. The layout accepts up to 4,194,304 viewport pixels. Tests
also cover invalid prepared inputs and a failed radial-gradient or dashed
border layout. In both paint failures, the last completed raster stays
readable. [Private limits](../tooling/tools/litehtml-probe/README.md#retained-probe-limits)

All 466 HTML tests and 441 build-logic tests passed on JDK 25. Benchmark
sources compiled, and Spotless and Markdown checks passed. With the
renderer absent, two tests passed and 27 renderer cases skipped. The
Linux x64 named JVM and GraalVM view rehearsals passed the retained resize
with the new pointer binding. A separate named consumer invoked that
binding on both runtimes and checked the original destination, an off-link
miss and a document whose root used `display: none`.

#### Rounded overflow hits

The probe tests rounded overflow using the same fitted Goldberry path it
paints. It applies the content clip to descendants and the border outline
to the overflow owner. Temporarily excluding clipped rendering items lets
litehtml's stacking order select through cutouts. The hit test restores the
visibility flags before returning. Keyboard focus uses rectangular fragment
bounds.

The fixture checks the raster and hits at padded, nested corners over a
lower link. It exercises a floated link and a floated plain cover. A fitted
content clip that reaches beyond its border curve exercises the engine's
floated box fallback. [Pointer runbook](../tooling/tools/litehtml-probe/README.md#open-the-retained-document-view)

On Linux x64, a named JDK 25 consumer and its GraalVM 25 Native Image both
resolved the nested cutouts and the upper link. The rebuilt JVM view still
passed its fixed-window pane resize check. All 470 HTML tests and 441
build-logic tests passed on JDK 25. Benchmark sources compiled, and Spotless
and Markdown checks passed. With the renderer absent, two tests passed and
31 renderer cases skipped.

#### Prepared images

The private view calls `ImageSource` on its layout worker. The retained
document memoizes prepared images and missing names. Its intrinsic layout
and replay use the same image. Replacing the resolver mounts a new retained
document in the same pane.

The image fixtures check a non-square image's flow size, a scaled and
clipped no-repeat background, and original names after resize. Unavailable
images render literal alt text, and unavailable CSS images leave their fill
visible. Image-only links use author alt in their accessible name.

On Linux x64, the named JVM and GraalVM 25 Native Image consumers checked
the image dimensions, alt text, background fill and cached lookups after
resize. The mounted test refreshed a missing image on resolver replacement.
A resolver failure surfaced after the downcall and left the previous raster
readable. All 474 HTML tests and 441 build-logic tests passed on JDK 25.
Benchmark sources compiled, and Spotless and Markdown checks passed.
With the renderer absent, two tests passed and 35 renderer cases skipped.
[Image runbook](../tooling/tools/litehtml-probe/README.md#use-prepared-images)

#### Engine-backed HTML promotion

`HtmlLayoutView` is a public Java widget in `goldberry-html`. It checks for
the optional classifier without loading it and opens the retained engine
on the layout worker. The classifier contains the engine ABI and upstream
notices. The Java artifact declares the FFM and resource metadata for
Native Image.

Showcase's HTML screen offers **Open offline preview**. The preview uses a
prepared image and routes link destinations to the field note in the
dialog. The screen selects `HtmlView` when the classifier is absent.

On Linux x64, the production classifier passed its ABI and licence checks.
A named consumer painted a prepared image with the classifier on the module
path and classpath. The same view painted in a GraalVM 25 Native Image,
and the JVM consumer parsed ordinary HTML with the classifier absent.
All 475 HTML tests, three classifier tests, 441 build-logic tests, 13
native-boundary tests and 43 focused Showcase tests passed on JDK 25.
With the renderer absent, three tests passed and 35 renderer cases
skipped. The named Showcase HTML screen painted three frames. A headless
run opened the promoted preview and activated a field note with Enter
through the production engine. The HTML gallery capture was retaken and
passed its scale checks.

An isolated Linux verification passed 462 HTML tests and nine focused
Showcase checks. Its HTML gallery image reproduced byte-for-byte.

The December 6 Snapshot built the HTML adapter and verified the packaged
classifier on Linux x64 and AArch64, macOS AArch64 and Windows x64. All eight
classifier jobs passed. [Snapshot CI](https://github.com/DigitalSmile/goldberry/actions/runs/47634303863)
[Engine-backed HTML guide](snapshot/components/content.md#engine-backed-html) ·
[View decision](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md)

### Sectioned Markdown and Showcase

`MarkdownView.sectioned()` mounts one section of a fully parsed document.
Readers can move with Previous, Next, or the heading chooser. Links and task
controls use the ordinary renderer, and selection and copy cover the current
section. The full view continues to support continuous scrolling and
cross-section selection.
[Section decision](snapshot/adr/0775-large-markdown-previews-mount-one-section.md)

On the local JDK 25 first-frame benchmark, a parsed 500 kB note mounted 43,674
elements in the full view and 60 in the sectioned preview. The corresponding
means were 1,625 ms and 21 ms on this run, with parsing excluded from both.
[Benchmark plan](document-and-sound-plan.md#rendering-follow-ups)

Showcase's **Markdown** screen opens a 240-section maintenance log from the
**Large Markdown preview** card. Its live editor and the **HTML** editor both
use named source fallbacks and show a Java highlighting provider. **Audio**
offers **Play cue** in the **Short UI sounds** card.
[Document examples](snapshot/components/content.md) ·
[Sound example](snapshot/components/media.md#short-ui-sounds)

JDK 25 passed all 437 HTML tests, 72 Showcase checks, and 11 repository
documentation checks. The new interaction tests reached distant
headings, copied the selected section, and activated its links and tasks by
keyboard. With the renderer absent, the bounded-mount test passed and the two
interaction cases skipped. The Showcase test reached section 240 and returned
to the same live editor. SDL's disk driver captured non-silent PCM from the
**Play cue** button. The Markdown screen painted three frames on the module
path. The search index now holds 267 cards. The Audio and Markdown gallery
goldens and the two-theme Markdown and Forms book images were retaken. The
Forms differences were limited to sidebar card counts.

### Continuous Markdown viewport

`MarkdownView.virtualized()` adds a continuous viewport for a bounded pane.
It mounts nearby top-level blocks while keeping the document-wide text order
for selection and copy. On JDK 25 with the Linux renderer, the virtual view
mounted 232 elements for the parsed 500 kB note, compared with 43,674 for the
full view and 60 for the sectioned view. Mean first-frame times on that run
were 70 ms, 1,986 ms and 22 ms respectively, with parsing excluded.

The **Large Markdown preview** card on Showcase's **Markdown** screen opens
the 240-section report as a continuous preview or a section browser. The
Showcase test reaches the end of the report by keyboard and closes the
preview with Escape. The card search entry and Markdown images include
both entry points.

All 450 applicable HTML tests passed. The 33 cases requiring the optional
litehtml adapter skipped. The new cases exercised Tab across distant links,
Home and End, task indices, live document shrink, and copy across unmounted
content. A held drag retained its selection after the anchor block unmounted.
With the renderer absent, the bounded-mount test passed and five interaction
cases skipped. HTML Javadoc, Spotless, Markdown and 39 documentation checks
passed.
[Guide draft](snapshot/components/content.md#large-markdown-previews) ·
[Viewport decision](snapshot/adr/0778-continuous-markdown-mounts-a-window-of-blocks.md)

### Document views and UI sound

`html-view` and `markdown-view` accept application-owned document sources
through `src=`. A bound value can override the prepared text. Named Markdown
fences and HTML code blocks can use a syntax highlighting provider without
changing selection or copy. Core now exposes short PCM effects through an
application-owned SDL player.
[Implementation plan](document-and-sound-plan.md) ·
[Document guide draft](snapshot/components/content.md) ·
[Sound guide draft](snapshot/components/media.md#short-ui-sounds)

JDK 25 passed all 434 HTML tests, 76 focused core tests and 27 tour tests
with the installed Linux renderer. The renderer-free check passed six
document-source cases and skipped the 40 cases that need the renderer. A
separate named-module provider painted the expected code spans in both views.
SDL's disk driver captured cues from two players and verified audio subsystem
release after both closed. The mdBook build and all 23 site and book Node
tests passed.

The focused Media and Showcase suites passed 29 and 129 cases respectively.
The two CoreAudio hardware cases skipped on Linux. The offscreen Vulkan lane
passed 185 GPU cases with one capability skip. Core and HTML Javadoc,
Spotless, Markdown, and the 39 focused repository documentation checks
passed. The Markdown Showcase screen presented three frames on the module
path using SDL's dummy driver.

The JDK 25 Markdown benchmark's 500 kB note contained 5,325 blocks and 43,674
elements. Styling averaged 190 ms and layout 67 ms. Parsing measured alone
averaged 19 ms. These local means guide the order of the next experiments.
They led to the [continuous virtual viewport](#continuous-markdown-viewport).

#### UI sounds with Media and recording

The Showcase consumer fixture opens Media and a microphone recording beside
the core cue player. SDL's disk driver captured both cues mixed over a PCM
WAV, delivered synthetic input after the cue player closed and released the
audio subsystem after all owners closed. The fixture passed on JDK 25 with
the installed Linux native library.

A private Linux PipeWire graph captured the same Media baseline and two
separate mixed cues through a virtual sink and source. Existing PCM clips
and backend mixing covered the fixture. Physical audio device checks
remain open.

### Hosted analysis follow-up

On `ecd37421`, the Qodana inspection ran and passed its High gate, and the
CodeQL workflow passed. Snapshot was still running when these results
were recorded.
[Qodana](https://github.com/DigitalSmile/goldberry/actions/runs/47647585685) ·
[CodeQL](https://github.com/DigitalSmile/goldberry/actions/runs/47647585731) ·
[Snapshot](https://github.com/DigitalSmile/goldberry/actions/runs/47647585753)

Snapshot on `2d09264c` failed the dark and light HTML guide image comparisons
on Linux, macOS and Windows. The images now show the offline preview entry
point. Qodana reported seven new High findings on the same commit. Six had
working-tree fixes and the seventh exposed a nullability mismatch in the
litehtml teardown stage. The stage now declares its nullable `Void` result,
and the retained-image test asserts it. All 483 HTML tests passed locally
with the renderer and litehtml probe installed. The local pull of the pinned
Qodana image timed out. Hosted verification of the fixes is pending.
[Snapshot run](https://github.com/DigitalSmile/goldberry/actions/runs/47634303863) ·
[Qodana run](https://github.com/DigitalSmile/goldberry/actions/runs/47634303640)

Qodana on `cebc5158` reported 293 findings, including 92 new findings and six
new High findings. The six High results caused the gate failure. The working
tree addresses the findings in Showcase bindings, HEVC parsing, FLAC buffers,
macOS audio visibility and tour host lifetime. The pinned Qodana 2026.3 image
pull stalled and timed out on retry. The configured gate still needs a hosted
run of these changes.
[Qodana run](https://github.com/DigitalSmile/goldberry/actions/runs/47550751885)

The CodeQL workflow completed on the same commit. The prior CI-equivalent
local report contains 92 findings in tracked files. Numeric conversions
accounted for 57. An isolated scan of `cebc5158` plus the analysis fixes used
CodeQL 2.27.6 and Java queries 1.12.2. It evaluated the same 240 queries and
reported 79 tracked findings. Thirteen cleared and zero were added. The cleared
findings covered validated CSS hex parsing, test range checks, and arithmetic
widened before multiplication. The isolated scan did not include the new
document and sound features. Its SARIF is
`build/reports/codeql/document-sound-follow-up.sarif`.
[CodeQL run](https://github.com/DigitalSmile/goldberry/actions/runs/47550751872) ·
[Local reproduction](testing.md#codeql-and-github-code-scanning)

#### Snapshot follow-up

Snapshot on `3fccbbfe` failed the Java-only Showcase document check and the
Home screen golden on Linux x64, macOS and Windows. The Windows jobs also
reported failures in Media HTTP resume, the video status-history assertion and
the SDL disk-audio fixture. All eight HTML classifier jobs and the Media
suite on Linux x64, Linux AArch64 and macOS passed. Pages and CodeQL passed.

The Java-only test now parses the KDL resources directly. The renderer-backed
test still inflates every screen against the application registries. The Home
golden includes the two new Showcase cards in the inventory text. The retake
matches the Windows output exactly and the macOS output within tolerance.
The video end-of-playback test waits for the listener to observe the terminal state
before it checks the delivered state history. The HTTP drop fixture isolates
its two deliberate disconnects from stall detection. The sound fixture reads
the capture after SDL closes its exclusive Windows output handle.

Qodana cleared the previous seven High findings and reported one new High
finding in the code highlighter. The validator now models the nullable
entries it handles at the provider boundary. Hosted verification of the
corrections is pending. On JDK 25, the Java-only Showcase document suite passed
with the three native cases skipped. With the renderer installed, all 18
focused Showcase tests and 84 playback and HTTP tests passed. The highlighter
regression, Spotless and Markdown checks passed.
[Snapshot run](https://github.com/DigitalSmile/goldberry/actions/runs/47640014001) ·
[Qodana run](https://github.com/DigitalSmile/goldberry/actions/runs/47640013985)

### Package granularity and CI follow-up

Core, native bindings, widgets, optional modules and the Showcase now have
smaller implementation packages. The number of production packages with more
than eight type files fell from 86 to 36. Published types keep their existing
names. Focused tests, imports, service descriptors and native metadata follow
the implementation. [Package decision](snapshot/adr/0771-java-packages-follow-implementation-responsibilities.md)

The Snapshot run on `c3ee6214` reported stale repository checks and the Format
Bar and pinned-header images covered by the [source audit](#java-source-and-test-audit).
The macOS HTTP header test also relied on seeking to a position that might
already be cached. It now forces a second range request. The Windows asset
download test now gives the headers time to arrive before it checks the
stalled body. [Snapshot run](https://github.com/DigitalSmile/goldberry/actions/runs/47538829270)

Source documentation checks now inspect Gradle project source directories and
the workflow directory. This avoids workspace metadata that can disappear
while verification is running. The Vulkan playback test also checks for the
Media native library before playing fixtures on a Vulkan-capable host.

The Snapshot Java command `build checkLicenses checkMarkdown` passed locally
on JDK 25 with the core, Media and Vector native library paths set as absent.
It ran PMD 7.30.0, Javadoc, Spotless, the two Media classpaths and 441
included-build tests. The asset timeout and Media range-header tests passed.

The installed Linux libraries passed the JDK 25 suites with 15,634 cases, 161
skips and zero failures. The dedicated offscreen suites passed 40 native and
185 toolkit GPU cases. The Showcase painted three frames on the module path.

Maven Central responded with HTTP 429 during Qodana's dependency resolution
and the previous Nightly's SpotBugs dependency resolution. These hosted jobs
need a new run to verify recovery. [Qodana](https://github.com/DigitalSmile/goldberry/actions/runs/47538829151) ·
[Nightly](https://github.com/DigitalSmile/goldberry/actions/runs/47520583387)

### Java source and test audit

The audit inventoried 4,318 Java files across 17 projects and 407 production
packages. It used the JDK 25 compiler tree for source and test discovery and
CodeGraph to trace callers before edits. The documentation fixes cover public
contracts, stale guide and build references, and the asset tooling's command
line and I/O behavior. Every exported production type has Javadoc. The
source-doc check now catches uppercase filenames such as `docs/TODO.md`.

SDL GPU call tables and the X11 and Wayland drag-out implementations have
dedicated packages. Their module visibility, native-image initialization and
foreign call metadata follow the moved types.
[ADR-0770](snapshot/adr/0770-native-protocols-and-gpu-call-tables-have-own-packages.md)

The test audit inventoried 11,075 test and benchmark annotations and checked
duplicates, conditional tests and assertions without a Goldberry subject.
Caret and divider checks now inspect the widget's rendered boxes. Platform
fallback checks report skips, and decode checks require a frame. Stale guards
for the removed benchmark inventory and the old CodeQL command were updated
with the current build workflow in view.

SDL disk capture can consume the input file while delivery is paused. The
native test checks a contiguous run of samples from the observed phase, and
the microphone integration checks the signal through listener and pull APIs.
The refreshed Format Bar goldens differ inside Lucide's updated link icon.
The pinned-header test uses a virtual clock to fix the scrollbar's fade phase
before taking its picture. The three Gradle test tasks that open the camera
run in order when they are part of the same build.

On JDK 25 with the Linux libraries, Gradle recorded 15,631 test cases, 137
skips and zero failures. Javadoc, Spotless and Markdown checks passed. The
guide-link checker passed for the changed Java sources, the mdBook build
succeeded, and all 23 site and book Node tests passed. The Showcase painted
three frames on the module path. The renderer-free run skipped all 44 selected
caret and split-pane cases. A parallel Gradle dry run confirmed the camera task
order. The offscreen lavapipe suites passed 40 native and 185 toolkit GPU
cases.

### Documentation and static analysis audit

The documentation audit removed delivered plans and dated investigations.
The current architecture, testing and release notes name the nested Gradle
projects and active workflows. The [downstream checklist](gaps/goldberry-gaps-plan.md)
retains open hardware checks, including camera access and denial in Flatpak.
The previous plans and measurements are available through the commit links
in the decision log and this page.

The hosted CodeQL run on `a6d3aaed` completed with CLI 2.27.6 and uploaded
its Java/Kotlin SARIF. GitHub's alert view maintains a branch and tool filter
independent of the Gradle result. The run log confirms upload and does not
list the dashboard's alerts. The separate Qodana job passed with 288 findings,
71 of them new Moderate findings. [CodeQL job](https://github.com/DigitalSmile/goldberry/actions/runs/47502560864/job/145619619681) ·
[Qodana job](https://github.com/DigitalSmile/goldberry/actions/runs/47502560912/job/145619619869) ·
[Local analysis reproduction](testing.md#codeql-and-github-code-scanning)

JDK 25 documentation, repository and inspection configuration tests passed.
The Showcase book markup suite ran against the installed Linux library. The
site and book passed all 23 Node checks and the mdBook build.

### Local CodeQL follow-up

CodeQL 2.27.6 with Java queries 1.12.2 ran the CI configuration on
`eec7d108`. It scanned 4,218 Java and Kotlin files and reported 109 findings
in tracked files. A separate finding came from SDL's cached Android sample.
[CodeQL reproduction](testing.md#codeql-and-github-code-scanning)

Oversized GraalVM version components now fail explicit parsing with the
version in the error. Invalid optional release metadata is ignored. The Ogg
fixture reader shares the production page reader's bounds checks. Drag-close
logs, picture-copy dispatch and scroll-scope overloads identify their paths
consistently. Pixel tests use integer bounds and mesh assertions identify the
failing mesh and triangle.

All 182 focused JDK 25 tests passed against the installed Linux libraries.
Spotless and Markdown checks passed.

The second scan evaluated the same 240 queries and scanned the same 4,218
Java and Kotlin files. It reported 92 tracked findings. Seventeen cleared
and zero were added. Remaining alerts include validated number conversions,
state changes through a native callback or while a lock is released, and
deliberate fixture behavior. The two MD5 reports compare reference checksums
from FFmpeg test fixtures. The raw local reports are under `build/reports/codeql/`.

### Reliability audit follow-up

- Desktop focus is recalculated when controls become disabled. Shutdown checks
  thread ownership before clearing the runtime. Single-instance launches retry
  connection setup for up to two seconds and send their arguments once.
- UI drains yield after 256 tasks. A failed timer leaves unattempted timers in
  the queue. [Event-loop decision](snapshot/adr/0766-the-ui-loop-drains-bounded-work-per-turn.md) ·
  [Launch handoff decision](snapshot/adr/0767-a-secondary-launch-waits-for-the-primary-socket.md)
- HTTP playback uses redacted diagnostic labels, and a listener that cancels
  opening prevents the retired worker from starting. SVG views use bounded
  previews and limit file and resource reads before parsing. [Media decision](snapshot/adr/0768-media-diagnostics-redact-source-credentials.md) ·
  [SVG decision](snapshot/adr/0769-svg-views-size-drawings-before-rasterizing.md)
- The weaver checks factory visibility for generated catalogues. Verified asset
  downloads are installed atomically. Showcase release uploads require a
  version-tag push, and the Maven rehearsal artifact includes the Media and
  Vector classifier JARs. [Release runbook](releasing.md#cutting-a-release)

JDK 25 passed 6,331 core tests, 110 weaver tests, four focused asset-cache
tests and 33 build-logic and documentation tests. Four live-popup cases
skipped. Two of 3,325 widget tests failed on the Format Bar goldens. An
isolated test of `a4671191` produced byte-identical actual and diff images
for both failures using the same installed library.

The Media, Vector and Showcase markup suites passed 2,093, 316 and 122
tests respectively with the staged Linux libraries. The platform and
sanitizer assumptions skipped 60 Media and Vector cases. PMD, Spotless,
Actionlint, the Markdown check and the mdBook build passed. The Showcase
also presented three frames on the module path with SDL's dummy driver.
The SVG thumbnail regression skipped when the configured renderer library
was absent.

### December dependency update

Gradle 9.9.3 pins the official distribution SHA-256. A fresh wrapper run
started on Temurin 25.0.5.1+2, and a separate run rejected a corrupt archive.
CI checks for the current Temurin 25 patch. Showcase pins GraalVM Community
25.6.5.1, which uses OpenJDK 25.0.5.1. The Linux x64 Showcase image built
with the refreshed libraries and painted three frames on the dummy driver.
[Gradle release notes](https://docs.gradle.org/9.9.3/release-notes.html) ·
[GraalVM release notes](https://www.graalvm.org/release-notes/25.6/)

The build catalog updates Error Prone, NullAway, Spotless with Palantir,
PMD and the SpotBugs plugin. The test tools advance to JaCoCo 0.8.16,
PIT 1.30.2 and JMH plugin 0.7.4. Showcase and the Media probe use Logback 1.6.8.
Spotless applied the formatter without source changes, and the JMH jar found
and ran the cascade benchmark in a forked JVM.
The renderer-free Gradle check, build-logic tests, license and Markdown checks,
and aggregate JaCoCo report passed. The woven Showcase action tests also
passed and JaCoCo reported on the resulting execution data. The renderer-free
Widgets mutation run generated 1,428 mutations and killed 447. The PIT report
includes timed-out mutations.

The module-path JVM Showcase also painted three frames on the dummy driver.
The local publication rehearsal wrote 17 POMs. A separate Gradle consumer
resolved the toolkit through the BOM and checked six classifier JARs. The
three non-host core classifiers used stand-ins to check package layout.

The catalog moves HarfBuzz to 15.2.0, SDL to 3.4.22 and dav1d to 1.5.5.
SDL now owns the bounded PipeWire frame wait. The downstream patch still
negotiates buffers and approves the camera once. The Linux x64 build matches
all 392 expected exports and passed 59 focused layout, shaping, subsetting and
caret tests. A private PipeWire 1.6.2 session delivered camera frames and closed
the camera after the virtual producer paused. Both SDL patches applied cleanly
to the new tag. On offscreen lavapipe, the native Vulkan suite passed 40 tests
and the GPU module passed 185. Hardware-dependent cases were skipped or
aborted by their assumptions. Media's GPU suite reproduced the same ten
three-level pixel differences with both the previous and upgraded libraries.
Showcase's GPU gallery produced byte-identical actual and diff images with
both libraries for its existing golden mismatch on lavapipe. The pinned-header
golden also fails on the previous library. The old and new captures differ
within a six-pixel-wide scrollbar region.

The dav1d tag resolves to the commit checked by Media packaging. The Linux x64
Media build passed its export and layout checks. The layout file matches the
tracked ABI snapshot.
The focused playback and decoder run passed 55 tests, including pixel goldens
and seek/redecode coverage for 8-bit and 10-bit AV1. All six Media native-library
tests passed, including the updated dav1d version check. The fresh Linux x64
ASan and UBSan build passed all 831 sanitizer tests without a sanitizer diagnostic.

Artifact upload and download, Actions Cache, Pages, Codecov and Qodana use
the December pins. Pages includes `.nojekyll` in its archive. Gradle setup
stays on v5 under the existing caching decision. Actionlint passed all 14
workflows, and all 23 site and book tests passed. Hosted jobs still need to
exercise artifact handoffs, caches and advisory reports.
[Gradle caching decision](../book/src/adr/0650-the-gradle-action-stays-on-its-open-source-major.md)

The md4c follow-up is in [TODO](TODO.md#dependency-maintenance).
Linux AArch64, macOS and Windows still need their native build and layout lanes.
The PipeWire fallback header change needs validation on the manylinux image.
The libyuv and minimp3 commit updates remain candidates for separate output
and decoding checks.

### Lucide and Nightly

Lucide 1.88.0 supplies 2,181 canonical icons and 325 aliases. Asset preparation
verified all 1,870 names from the previous release, including the 53 names
that now resolve through aliases. The Showcase lists the canonical icons
under 45 categories and expands inherited categories during asset generation.
The renderer refreshed 38 Showcase and shell PNGs and 24 guide WebPs, and
the Showcase search index reflects the new counts. The GPU gallery reference
picked up the same 60 sidebar pixels. The separate Affix scrollbar mismatch
also reproduces with the previous icon set. All 855 selected JDK 25 tests
passed across asset preparation, core icon lookup, KDL, Showcase rendering
and build logic.
[Lucide release](https://github.com/lucide-icons/lucide/releases/tag/1.88.0)

Nightly #84 built libgoldberry, passed PIT and passed all benchmark jobs.
SpotBugs failed when Maven Central returned HTTP 429 for the analyzer and its
dependencies. The workflow now lets Gradle wait between its existing
download retries and retries the same commit at the next schedule after a
failure or cancellation. Local checks covered the schedule gate, recovery
from two HTTP 429 responses and immediate failure on HTTP 403. The changed
workflow still needs a hosted run. The Nightly SpotBugs command and actionlint
passed locally.
[Nightly #84](https://github.com/DigitalSmile/goldberry/actions/runs/47520583387)

### Release preparation

The release documentation is in the book, with an
[upgrade guide in the changelog](../CHANGELOG.md#breaking-changes) and
release notes on the landing page. The [decision log](../book/src/adr/README.md)
has a topic index and a register of retired numbers. The
[release checklist](releasing.md#preparing-a-release) covers promotion,
verification and tagging. The [2026.3 notes](../CHANGELOG.md#20263--2026-11-28)
match the documented stable install coordinates. The development build is
on the `2026.4-SNAPSHOT` line.
The desktop guide now uses a content pane up to 1,120 px wide.

Local release checks passed on JDK 25 with the Linux libraries:
repository and guide tests, Showcase book samples and screenshot goldens,
Javadoc, Spotless, Markdown and release licence disclosure. The book and
website rendered locally, and the site script tests passed.

The 2026.3 release-mode rehearsal generated the GitHub release notes and
packaged the Linux x64 UI, media and SVG classifiers. All 17 Maven POMs
were published and signed in an isolated local repository with a disposable
key. The JPMS Showcase presented three frames with the dummy driver.
The release workflow covers the remaining target builds and production signing.

The first `v2026.3` run drafted the GitHub Release. Its Linux x64, macOS and
Windows verification jobs found 27 guide sections that the Showcase did not link
after the book promotion. The existing cards now link those sections, and
the search index and affected gallery screenshots were regenerated.
[Release CI](https://github.com/DigitalSmile/goldberry/actions/runs/46145564467)

Xiph's GitLab returned HTTP 502 and 504 while Media cloned Theora on all four
release targets and in the sanitizer lane. The retry passed that checkout,
then hit the same outage fetching Ogg and FLAC. The Media superbuild uses
Xiph's official GitHub mirrors for Theora, Opus, Ogg, Vorbis and FLAC. Each
catalog tag resolves to the same commit on both hosts.
[First Media failure](https://github.com/DigitalSmile/goldberry/actions/runs/46145564467/job/140980735268)
[Retry Media failure](https://github.com/DigitalSmile/goldberry/actions/runs/46148734620/job/140990390965)

Linux aggregate coverage caught a race in the camera's frame test: the
picture becomes visible before the capture thread calls its listeners. The
test now receives each delivered picture through a queue. [Known failure signatures](#known-failure-signatures)

Manual Showcase testing passed on macOS, Linux and Windows, as reported on
2026-11-28 for the recent changes through `21a04a79`. The same day's native
resize runs provide the first real-display measurements for all three desktops.
[Desktop resize measurements](#desktop-resize-measurements)

The Showcase search index now matches the ray-traced room card. The index
test reports the first differing entry in CI.
[ADR-0755](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/adr/0755-the-search-test-names-the-first-stale-card.md)

The Showcase presents its first frame before registering the tray. The median
in fifteen paired native Linux runs fell from 248.5 ms to 229.7 ms. The
macOS Showcase job reports the timeline for measuring the Cocoa launch path.
[ADR-0753](../book/src/adr/0753-the-showcase-presents-before-registering-its-tray.md)

The Showcase's native-library check closes its test SVG. CodeQL v4 scans
default-branch pushes.
Local scans verified 14 CodeQL fixes, including private directories for the
default single-instance lock and the POSIX long-path socket.
[ADR-0754](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/adr/0754-the-native-library-check-closes-its-svg.md)

`:example:prepareAssets` reports downloads on a cold cache. Its downloader
retries when a server stalls sending headers or body data. Loopback tests
exercise both stalls and check that a retry writes the complete archive.
[ADR-0752](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/adr/0752-asset-downloads-retry-when-the-response-stalls.md)

On macOS, SDL places its Metal view beneath embedded web pages on each claim.
The Showcase room offers **Auto** for tracing with the available backend and
**GPU compute** for tracing on the canvas's Metal, Vulkan or Direct3D device.
[ADR-0751](../book/src/adr/0751-embedded-pages-stay-above-metal.md)

Showcase CI builds one executable per desktop target with the core library,
web-view shim, media codecs and SVG renderer. It checks the loaders and then
runs the window before uploading the image. The Linux x64 archive passed
the loader check after extraction and painted 300 frames with SDL's dummy
driver. [ADR-0750](../book/src/adr/0750-the-native-showcase-embeds-its-codec-library.md)

HTML and Markdown can hyphenate English prose when a line wraps. The visible
hyphen is included in link and selection geometry, and copied words keep their
original spelling. In the Linux x64 native showcase, a 64 px HTML link wrapped
onto three lines and followed its target from the second line. [ADR-0749](../book/src/adr/0749-document-hyphenation-preserves-source-offsets.md)

HTML and Markdown prose now wraps as shaped paragraphs. CSS justification,
wrapped links, embedded images and document selection share the line geometry.
[ADR-0748](../book/src/adr/0748-document-prose-uses-shaped-paragraphs.md)

The SVG reader checks XML characters before calling ThorVG. The software
rasterizer now renders a closed cubic identically to its two halves on the
regression image. [ADR-0745](../book/src/adr/0745-thorvg-is-patched-where-hostile-geometry-took-the-process-down.md)

The vector CI jobs exercise ThorVG independently. Snapshot and release builds
also check offscreen SVG widgets with both native artifacts before publishing.
[ADR-0746](../book/src/adr/0746-goldberry-vector-is-built-on-four-targets-and-carried-in-the-native-image.md)

The Linux x64 native showcase corrected both fields on the Spelling card on
X11 and Wayland. After scrolling, Shift+F10 opens the menu beside the focused
field. On both displays undo restored the original multiline note.
[Spelling showcase verification](#native-spelling-checks)

The spelling menu handles suggestions that arrive after its first frame. Enter
takes the first suggestion, and a user who has moved to another command keeps
that selection when the new rows arrive.
[ADR-0737](../book/src/adr/0737-a-misspelled-words-menu-opens-at-once-and-fills-in.md)

### Website

The landing page covers the 2026.3 release. Its feature cards lead with live
KDL and CSS, offscreen JUnit tests and build-time model binding. The other
cards group GPU layers, editors and document views, and playback and capture.
The hero and gallery use Showcase golden images. The deployment section
explains the JVM and native-image packages, and the download buttons use the
tag that matches the install version. [Site maintenance](../site/README.md),
[ADR-0757](snapshot/adr/0757-the-site-pins-showcase-downloads-to-the-release.md)

The Pages build and mdBook rendered locally. All 38 local landing-page links
and anchors resolve. The 23 Node tests and 27 JDK 25 site and decision-log checks
passed. Chromium verified widths from 320 to 1440 px, both themes, gallery and
code tab keys, the source preview, and the prerendered content with JavaScript
disabled. The Java quick-start example compiled on JDK 25.

### Downstream gaps

The 2026.3 audit found ten implemented Lantern requests, one packaging
answer and one declined request. Tessera can use the Weaver and its Gradle
plugin, rich input, capture, SVG and spell checking in the public 2026.3
release. Vector builds and tests passed on all four release targets, and
all four classifiers are on Maven Central. The gap plan lists the
remaining Tessera work. [Gap plan](gaps/goldberry-gaps-plan.md#open-work),
[release](https://github.com/DigitalSmile/goldberry/releases/tag/v2026.3),
[release CI](https://github.com/DigitalSmile/goldberry/actions/runs/46150791495)

The audit passed 144 focused JDK 25 tests covering the book, publishing,
the Weaver plugin, capture, desktop APIs, embedded web views, spelling and
SVG rendering with the Linux libraries.

### Reliability audit

The December audit fixes cover resource cleanup after partial startup and
shutdown, SDL subsystem ownership, Windows keychain identity, input geometry
and multiple mouse buttons. They also cover ordered model notifications,
retained list measurements, form validation, inherited styles and KDL node
separators. Media bounds retained seek data by allocated memory, and new SVG
views read replaced files. The weaver reconciles generated registrations on
incremental builds, and workflow uploads include nested project outputs.

Focused JDK 25 probes cover the original failure cases. The Linux Gradle
run with the installed desktop, media and vector libraries recorded 12,697
passing tests and 64 skips. The module-path Showcase presented three frames
with SDL's dummy driver. All 122 guide markup tests and the final input suite
passed. Renderer-dependent tests skipped with the library path set to a
missing file. The Windows credential tests used a fake native store with
case-insensitive target lookup.
[Window lifetime decision](snapshot/adr/0762-the-window-runtime-releases-its-own-resources.md),
[Windows credential decision](snapshot/adr/0761-windows-credential-targets-preserve-key-identity.md)

### Desktop resize measurements

On 2026-11-28, the native Showcase opened the Text screen at 960×640 logical
pixels and resized toward 1280×800 with `--frames=300`. The three logs identify
Goldberry `2026.2-SNAPSHOT` and SDL 3.4.18. The build commits remain unconfirmed.

| System | Video driver / GPU API | Scale | Refresh | GPU presentations | Late | Paint mean / worst (ms) | Estimated fps |
|---|---|---:|---:|---:|---:|---:|---:|
| Ubuntu 26.04.1 LTS x64, Core i7-4790K, GeForce GTX 1660 Ti | X11 on Wayland / Vulkan | 100% | 99.9 Hz | 300 | 13 | 18.54 / 443.69 | 45.2 |
| macOS Tahoe 26.7.3, 14-inch MacBook Pro (2021), M1 Pro, 32 GB | Cocoa / Metal | 200% | 120.0 Hz | 301 | 16 | 15.81 / 151.10 | 49.9 |
| Windows 11 x64, Ryzen 7 5800X, 64 GB, GeForce RTX 5070 Ti | Windows / Direct3D 12 | 100% | 144.0 Hz | 300 | 7 | 17.11 / 859.39 | 54.9 |

The fps estimate divides 299 frame intervals by the time between the first
GPU presentation log and the 300-frame stop message. macOS logged 301 total
presentations after the stop message. The last reported sizes were 1108×788
on Linux and 1259×800 on macOS and Windows.

Showcase CI runs a 300-frame resize on Linux, macOS and Windows. CI checks the
frame count and reports timings. [Showcase workflow](../.github/workflows/showcase.yml)

On 2026-12-06, the same Linux machine ran the JDK 25 module-path Showcase
with SDL 3.4.22 and Vulkan through XWayland and native Wayland on the same
99.9 Hz GNOME display. Both runs started at 960×640, requested a resize
toward 1280×800 and shut down at the 300-frame limit.

| Client | GPU presentations | Late | Resize acknowledgements | Last size | Paint mean / worst (ms) | Estimated fps |
|---|---:|---:|---:|---|---:|---:|
| XWayland | 302 | 23 | 125 | 1085×765 | 24.35 / 1150.92 | 39.2 |
| Native Wayland | 300 | 128 | 288 | 1259×800 | 41.74 / 1461.42 | 22.1 |

The presentation counts include frames in flight at exit. Both runs used
GPU presentation throughout. The display ran at 99.9 Hz for these runs.

#### Matched transitions at 60 Hz

The December 6 follow-up used the same display at 2560×1440, scale 1.0 and
59.951 Hz. Both runs painted 300 frames through Vulkan and exited cleanly.
The display returned to 99.946 Hz after the runs. The comparison used 138
common transitions between consecutive painted frames, matched by their
acknowledged logical and physical sizes.

| Client | Late frames in full run | Median frame (ms) | Median paint (ms) | Median present (ms) |
|---|---:|---:|---:|---:|
| XWayland | 11 | 37.307 | 32.011 | 4.537 |
| Native Wayland | 54 | 54.301 | 48.915 | 3.857 |

Median paint alone exceeded the 16.7 ms frame budget on both paths. The
draw phase accounted for median times of 30.731 ms on XWayland and 46.535 ms
on native Wayland. The Linux 60 fps target remains open, and macOS and
Windows still need 60 Hz runs. Applying the same comparison to the earlier
99.9 Hz traces matched 115 transitions. Their median frame times were
39.050 ms on XWayland and 40.183 ms on native Wayland.
[Comparison procedure](#compare-showcase-resize-traces) ·
[Resize timing decision](snapshot/adr/0779-resize-timings-compare-acknowledged-size-transitions.md)

### Local GPU and Media verification

On 2026-12-06, JDK 25 with the Linux x64 renderer and Mesa 26.0.8 lavapipe
passed 40 native GPU tests and 185 optional GPU tests. Unavailable capabilities
accounted for the remaining skips and aborts in those lanes. Media's GPU
suite passed nine cases and failed ten with lavapipe's default filter. The
failures were in 8-bit I420 video, including direct and staged plane paths.
Their worst channel delta against CPU presentation was three. The 10-bit
and HDR cases passed. With `GALLIVM_PERF=no_aos_sampling`, all 19 passed.
The 8-bit worst channel delta returned to two with the same shaders and fixtures.
[Media GPU parity check](#media-gpu-parity-on-linux)

The host's GeForce GTX 1660 Ti on driver 610.57.04 exposes Vulkan Video
decode for H.264, H.265 and VP9. It passed all 19 Media GPU parity tests,
23 applicable Vulkan Video checks and all 18 Vulkan ray-tracing tests. A
new 10-bit AV1 Main fixture adds a P010 checksum and a profile and extent
check. Both AV1 hardware decode cases skipped because the device lacks the
decode extension.

The first Media run alongside lavapipe reported one network playback
failure. The focused run and the full isolated Media suite passed that
case. The isolated suite passed 2,099 tests, with 60 skips.
[GPU worklist](gpu-gaming-plan.md) · [Media worklist](#media)

### Module layout

The `:tooling` parent groups `:tooling:assets`, `:tooling:bom` and
`:tooling:toolkit`. The `:build-logic` included build, analysis
configuration and developer scripts also live under `tooling/`.
The asset compiler has its own build classpath, the BOM publishes version
constraints, and the toolkit publishes the umbrella dependencies.
[Tooling map](ARCHITECTURE.md#distribution-and-assets),
[ADR-0760](snapshot/adr/0760-repository-tooling-shares-a-gradle-parent.md)

Verified on JDK 25. The included build's repository tests, its standalone
Pages checks, the asset tool and icon tests, and the PMD and SpotBugs checks
on common passed. Core, emoji and the Showcase regenerated their assets.
The BOM and umbrella publication metadata matched the existing dependency
contracts, and the Showcase painted three frames on the module path.

The `:native` parent groups `:native:libgoldberry`, `:native:weaver` and
`:native:gradle-plugin`. The library publishes as `goldberry-natives` and
uses the `dev.goldberry.natives` JPMS name. The weaver and its Gradle
plugin use their established publication identities. The distribution
projects and the asset preparation tool keep distinct Gradle roles.
[Native project map](ARCHITECTURE.md#native-projects),
[ADR-0759](snapshot/adr/0759-native-bindings-and-build-tools-share-a-gradle-parent.md)

Verified the native project move on JDK 25 and Linux x64. Publication
checks resolved the main jar, the Linux classifier and the Gradle plugin
marker. Fresh CMake configuration found the root version catalog and all
392 exports. The repository, native bindings, weaver, Gradle plugin and
microphone tests passed, and the Showcase painted three frames on the
module path.

The eight opt-in libraries live under `optional/` as `:optional:<name>`
Gradle projects. The Showcase, publication, native and CI tasks use the
new paths. Camera's API still exposes media, and the media test suite
exercises playback with and without GPU on the classpath.
[Dependency map](ARCHITECTURE.md#optional-modules),
[ADR-0758](snapshot/adr/0758-optional-libraries-share-a-gradle-parent.md)

Verified on JDK 25 and Linux x64. The repository guards and the optional
library suites passed, including the media run with GPU absent and renderer
tests with `libgoldberry`. The built Showcase painted three frames on the
module path. Generated POMs and Gradle metadata kept the existing scopes.
Media and vector built in fresh CMake work directories, and both classifier
jars loaded their native libraries. Previously configured CMake work
directories still record the former absolute paths.
