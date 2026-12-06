# Goldberry — Testing Approach

Start with JDK 25. The Java-only build checks the same Gradle gates as the
Linux Java job and skips suites that need native libraries. Use the
platform-specific lane to verify a change to an ABI, desktop integration
or rendered result. [Contributing guide](../book/src/contributing/testing.md)

## 0. Principles

Assert behaviour through the normal entry point. Use a virtual clock for UI
timers and animations, and give asynchronous tests a hang guard. Use the
benchmark source set for elapsed time and the test suite for exact results,
work counts and bounds on resources.

Each test should identify a Goldberry contract and exercise it with an input
that could expose a regression. Platform and dependency tests cover the toolkit
boundary, such as a native layout, failure translation or an installed artifact.
Report an unavailable platform or device as a skip. For a test that can produce
zero events or frames, require at least one result before checking its contents.

## 1. Test kinds

### 1.1 Unit tests (JUnit Jupiter)

Use JUnit Jupiter for logic and lifecycle tests. The dependency catalogue
pins JUnit 6. The chart stack also uses jqwik for generated inputs.

### 1.2 Widget & interaction tests (headless backend)

Install a fresh headless backend per launch. Use `HeadlessRuntime` for a test
that mounts widgets which post to the UI thread, and `TestClock` with
`DrivenRuntime` or `Offscreen` when advancing time. Assert focus and input
through widget behaviour, IDs or semantics. Test tasks fix the primary
shortcut modifier to Ctrl so input tests exercise the same keys on every
desktop.

### 1.3 Golden-image tests

Goldens share one reference set across platforms. `GoldenImage` and
`Tolerance.RASTER` define the pixel comparison. Ordinary golden assertions
sweep additional scales. `-Dgoldberry.golden.scales=false` disables the sweep
for diagnosis. The guide's widget and screen pictures use their own fixed
scale and file paths under `book/src/images/`.

CI uploads expected, actual and diff images on failure. After an intentional
change, run `./gradlew blessGoldens` with the required native libraries and
review the image diff. The [book runbook](book.md#style) lists the separate
commands to retake guide pictures.

### 1.4 Native layer

`RendererRequirement.enforce()` guards tests that paint. Supply an existing
`libgoldberry` to exercise rendering, the layout probe and native lifecycles.
Set `goldberry.native.required=true` to fail when the library is absent. For
the web view, put its shim beside that library and use
`goldberry.webview.required=true` to require its ABI test.

```sh
./gradlew :native:libgoldberry:test :core:test :widgets:test \
    -Pgoldberry.skipNative=true -Dgoldberry.native.library=/path/to/libgoldberry.so \
    -Dgoldberry.native.required=true
```

Media and Vector have independent codec and SVG test lanes. Use
`-Pgoldberry.media.libdir=/path/to/media` and
`-Pgoldberry.vector.libdir=/path/to/vector` with the installed libraries.
Their workflows pass the corresponding `required` property and run sanitizer
jobs.

When a build includes the native, Camera and Showcase test tasks, Gradle runs
them in that order. Their live tests may open the same host camera with
different formats.

### 1.5 Performance (JMH and frame budgets)

`./gradlew benchmark` runs the benchmark suites. `./gradlew :core:jmh` runs
the forked cascade benchmark. Use deterministic work counts in ordinary tests
and record the machine, backend and configuration when comparing measurements.
[Benchmarks workflow](../.github/workflows/benchmarks.yml)

### 1.6 Dual-mode and native-image lanes

The Java CI lane runs the suites in separate Gradle invocations, first with
reflective binding and then with `-Pgoldberry.nativeImage=true`. Weaving
rewrites class files in place. The Showcase workflow builds a real GraalVM
native image, checks library loading and presents 300 frames during a resize.

### 1.7 Accessibility and design-system checks

Catalogue tests read the widget registry. The semantics sweep exercises
roles and names, and contrast tests read the theme tokens. Add relevant
keyboard and semantics assertions when adding a widget. The platform
screen-reader bridge is on hold.
[Accessibility decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## 2. Architecture & static analysis gates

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
  run in separate Actions workflows. See the [Qodana section](#qodana--intellijs-inspection-set)
  for its local scan and gate.

### CodeQL and GitHub code scanning

The [CodeQL workflow](../.github/workflows/codeql.yml) traces `compileJava`
and `compileTestJava` on JDK 25. It runs the default Java/Kotlin queries
and adds the repository’s [security-and-quality suite](../tooling/config/codeql/goldberry.qls).
[ADR-0548](../book/src/adr/0548-four-codeql-queries-that-only-report-false-positives-are-excluded.md)
records four reviewed exclusions.
`./gradlew build` and `./gradlew check` run the Gradle verification suite
without invoking the CodeQL extractor or queries. A successful CodeQL job
can upload findings to [GitHub code scanning](https://github.com/DigitalSmile/goldberry/security/code-scanning).

The dashboard shows alerts for the selected branch, tool and state. A
local SARIF file records one scan, before GitHub associates results with
existing alert records and applies dashboard filters. Match the branch,
commit, analysis category and filters when comparing counts.
[GitHub alert filters](https://docs.github.com/en/code-security/how-tos/manage-security-alerts/manage-code-scanning-alerts/assess-alerts)

Run the comparison in a checkout free of native dependency caches. A working
tree with `native/libgoldberry/.deps/` can include SDL's Android sample in local
SARIF. Check each alert location against `git ls-files` before comparing the
repository count with CI.

To reproduce a run, use its commit and the CLI bundle version from its log.
Run the CLI in a clean checkout with JDK 25 so the extractor observes Java
compilation. The build skips the native superbuild.
[CodeQL CLI bundles](https://github.com/github/codeql-action/releases)

```sh
scan_dir=$(mktemp -d)
cat > "$scan_dir/config.yml" <<'YAML'
queries:
  - uses: ./tooling/config/codeql/goldberry.qls
YAML
codeql database create "$scan_dir/db" --language=java-kotlin --source-root=. \
    --codescanning-config="$scan_dir/config.yml" \
    --command='./gradlew compileJava compileTestJava -Pgoldberry.skipNative=true --no-daemon --no-build-cache'
codeql database analyze "$scan_dir/db" \
    --format=sarif-latest --output="$scan_dir/codeql.sarif"
jq -r '.runs[].results[].ruleId' "$scan_dir/codeql.sarif" | sort | uniq -c
```

## 3. Coverage

The JaCoCo test tasks write separate execution data for reflective and
woven binding. `testCodeCoverageReport` merges it for the modules named in
the root aggregation. The reports are published as CI artifacts. Module
coverage floors were removed in
[ADR-0560](../book/src/adr/0560-no-test-compares-a-duration-with-a-bound-and-no-module-has-a-coverage-floor.md).

## 4. CI matrix

| Lane | Workflow | Checks |
|---|---|---|
| Java-only | [Linux](../.github/workflows/linux.yml) | Build, licences and Markdown, then woven tests and aggregate coverage |
| Per-platform | [Linux](../.github/workflows/linux.yml), [macOS](../.github/workflows/macos.yml), [Windows](../.github/workflows/windows.yml) | Native build and verification, ABI probes, widget and raster tests. Linux verifies Wayland through Weston and GPU on lavapipe. macOS runs Metal GPU tests, and Windows runs the live tray suite |
| Native optional libraries | [Media](../.github/workflows/media.yml) and [Vector](../.github/workflows/vector.yml) | Build and test the optional classifiers on the four targets and run sanitizer lanes |
| Native Showcase | [Showcase](../.github/workflows/showcase.yml) | Verify embedded libraries, present frames while resizing and package the three desktop executables. Runs on tags or on dispatch |
| Repository analysis | [CodeQL](../.github/workflows/codeql.yml) and [Qodana](../.github/workflows/qodana.yml) | Separate static analysis scans |
| Nightly | [Nightly](../.github/workflows/nightly.yml) | PIT mutation testing, SpotBugs reports and benchmarks when relevant inputs change. Dispatch can run the workflow on demand |
| Packaging | [Snapshot](../.github/workflows/snapshot.yml), [Release](../.github/workflows/release.yml), [Publish](../.github/workflows/publish.yml) | Run the library verification matrix and stage or publish the complete artifact set |
| Pages | [Pages](../.github/workflows/pages.yml) | Check site and book scripts, guide links and the assembled deployment |

Start with the failed test's check annotation, then read the job log and
artifacts for the matching lane.

### Windows CI diagnostics

The Windows build samples Gradle test-worker stacks every two minutes. Look
for `Sampling Gradle workers` in the **Build and test against it** step, which
has a 30-minute timeout. Vector verifies its own workflow artifacts. On
Windows failure it reads the runner's Java Application Error events and
keeps JVM crash reports.
[Windows build](../.github/workflows/windows.yml) · [Vector](../.github/workflows/vector.yml)

### Known failure signatures

- `CamerasTest.frames` failed while counting callbacks in Linux Java coverage.
  Publishing the picture and notifying listeners happen separately. The test
  now waits for each delivered picture through a queue. [Release coverage failure](https://github.com/DigitalSmile/goldberry/actions/runs/46149502873/job/140992834719)
- Earlier timing and test-fixture diagnoses are in the [historical flake ledger](https://github.com/DigitalSmile/goldberry/blob/b029f73278c2e4adb23778c7428e711e79de1ecf/docs/flaky-tests.md).

## 5. Contributor workflow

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
[Recorded checks](status.md#local-gpu-and-media-verification)

## 6. Repository drift guards

Run the included-build `./gradlew :build-logic:test` after changing the build,
release scripts or documentation. It covers the guide, source documentation,
decision log, module layout, licensing, publication and site. `BookMarkupTest`
in `:example` inflates guide samples against the real catalogue.

## 7. Connecting Qodana and Codecov

The Linux and Qodana workflows read their connection tokens from Actions
secrets.

### Codecov — PR diff coverage

Set `CODECOV_TOKEN` to the repository upload token to enable the coverage
upload in Linux CI. The action sends the aggregate JaCoCo XML with flag
`jvm` and uses `fail_ci_if_error: false`. Actions keeps its own coverage
artifact whether Codecov receives the upload.
[Linux Java job](../.github/workflows/linux.yml)

### Qodana — IntelliJ's inspection set

`./gradlew build` and `./gradlew check` run the Gradle verification suite.
Qodana runs IntelliJ inspections in a separate Actions job. It imports the
Gradle project into the linter, using the JDK and exclusions in
[`qodana.yaml`](../qodana.yaml). The
[inspection profile](../tooling/config/qodana/profile.yaml) extends
`qodana.starter`, enables `unused` at weak-warning severity and describes
which resource types have owners. [ADR-0498](../book/src/adr/0498-qodana-reads-a-reviewed-profile-and-a-bound-value-may-be-null.md)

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

The [workflow](../.github/workflows/qodana.yml) checks out the PR head and
uses incremental analysis for pull requests. Default-branch pushes and
manual dispatches scan the checked-out project. The job runs when either
`QODANA_TOKEN_2096098759` or `QODANA_TOKEN` is configured and uploads its
results as the `qodana` artifact. For a count in Qodana Cloud, record the
report's commit, scope, severity and baseline filter before comparing it
with the job summary or artifact.

#### Reproduce a hosted run locally

Use the run's commit SHA and linter image from its log. Clone into a fresh
directory with Git history so the checkout matches CI and the container
writes into a disposable copy. The example scans the current checkout's
pinned release. For PR analysis, add `--diff-start <base-sha>` and
`--diff-end <head-sha>` after the image name, using the diff endpoints
reported by CI. [Incremental analysis](https://www.jetbrains.com/help/qodana/qodana-incremental-analysis.html)

```sh
sha=$(git rev-parse HEAD)  # Replace with the CI run's SHA to reproduce it.
scan_dir=$(mktemp -d)
git clone --no-hardlinks --no-checkout . "$scan_dir/source"
git -C "$scan_dir/source" checkout --detach "$sha"
mkdir "$scan_dir/results"
docker run --rm \
  -v "$scan_dir/source:/data/project" -v "$scan_dir/results:/data/results" \
  jetbrains/qodana-jvm-community:2026.3 \
  --baseline tooling/config/qodana/baseline.sarif.json
```

Compare the linter version and baseline states in the two SARIF reports.
An `absent` row comes from the baseline and records a finding missing from
this scan's result. The Qodana severity names in the HTML report map to
IntelliJ severities in SARIF. Check `log/` and `projectStructure/` if the
checked-out modules or import differ. [Output files](https://www.jetbrains.com/help/qodana/qodana-inspection-output.html)

```sh
jq -r '.runs[].results[] | [.baselineState // "unclassified",
  .properties.ideaSeverity // .level, .ruleId] | @tsv' \
  "$scan_dir/results/qodana.sarif.json" | sort | uniq -c
```

To refresh the baseline after reviewing the findings, scan without
`--baseline`. Keep `$schema`, `version`, the run's `tool.driver` name,
full name and version, `originalUriBaseIds` and `results`.
