# Goldberry — Testing Approach

Start with JDK 25. The Java-only build checks the same Gradle gates as the
Linux Java job and skips suites that need native libraries. Use the
platform-specific lane to verify a change to an ABI, desktop integration
or rendered result. Use [Verification](verification.md) to choose checks and
track outstanding work. [Contributing guide](../book/src/contributing/testing.md)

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
pins JUnit 6. Chart and Markdown property tests compile against `jqwik-api`
and run with `jqwik-engine`. Add a jqwik extension only if a generator uses it.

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

On Linux set `LD_BIND_NOW=1` to resolve the shim's imports as it loads.
The ABI tests can run without a display. For the [live page tests](verification.md#ci-matrix),
install the full WebKitGTK 4.1 runtime with its helpers. Use a private
display and data directory. Xvfb needs a software EGL provider such as
Mesa. Both Linux CI jobs use `dbus-run-session -- xvfb-run -a` and
require the initialization, sign-in and exit tests to run without skips.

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

To reproduce the Linux x64 classifier jobs, extract the same run's
`media-natives-linux-x64`, `vector-natives-linux-x64` and `html-natives-linux-x64`
into `media-natives/`, `vector-natives/` and `html-natives/` in the checkout.
Install the GStreamer plugins
listed in the [Media workflow](../.github/workflows/media.yml) for
the required platform decoder checks.

```sh
bash .github/scripts/verify-optional.sh media
bash .github/scripts/verify-optional.sh vector
bash .github/scripts/verify-optional.sh html
```

Snapshot and Release use one Apple Silicon job for the desktop and all
three optional libraries. The [macOS action](../.github/actions/macos-classifier/action.yml)
downloads each classifier by its upload ID before calling the verification
script. A failed download gets one further attempt. A failed check blocks
publication. Rerunning that job rebuilds the Mac artifacts. A standalone
module build still requests its own Mac.

The full Java build runs formatting, static analysis, Javadoc and benchmark
compilation. The classifier jobs run the suites that consume the artifacts.
Keep the task lists in sync when adding a suite. The root build checks
Maven Central first and Google's mirror second for project dependencies.
To reproduce Nightly's [PIT dependency order](verification.md#project-dependency-repository-order),
run `./gradlew pitest -Pgoldberry.mirrorFirst=true --no-daemon --continue`
after building the host library. This invocation tries Google's mirror first.
[Classifier checks](verification.md#apple-silicon-runner-capacity)

When a build includes the native, Camera and Showcase test tasks, Gradle runs
them in that order. Their live tests may open the same host camera with
different formats.

### 1.5 Performance (JMH and frame budgets)

`./gradlew benchmark` runs the benchmark suites. `./gradlew :core:jmh` runs
the forked cascade benchmark. Use deterministic work counts in ordinary tests
and record the machine, backend and configuration when comparing measurements.
[Benchmarks workflow](../.github/workflows/benchmarks.yml)

#### Compare Showcase resize traces

[Resize capture and comparison commands](verification.md#compare-showcase-resize-traces)

### 1.6 Dual-mode and native-image lanes

Weaving rewrites class files in place. Use separate Gradle invocations for
reflective and woven checks. [CI matrix](verification.md#ci-matrix)

### 1.7 Accessibility and design-system checks

Catalogue tests read the widget registry. The semantics sweep exercises
roles and names, and contrast tests read the theme tokens. Add relevant
keyboard and semantics assertions when adding a widget. The platform
screen-reader bridge is on hold.
[Accessibility decision](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)

## 2. Architecture & static analysis gates

[Build and static analysis checks](verification.md#static-analysis)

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

Run both commands on the same sources to reproduce the Linux report.

```sh
./gradlew test -Pgoldberry.skipNative=true
./gradlew test testCodeCoverageReport -Pgoldberry.skipNative=true \
    -Pgoldberry.nativeImage=true -Pgoldberry.coverage.both=true
```

The [project list](../tooling/build-logic/src/main/java/dev/goldberry/build/testing/BindingCoverage.java)
covers Common, Core, Widgets, the ten optional libraries, Weaver and
Showcase. The report excludes the native bindings and generated widget
catalogues. Each suite saves its classes with the probes in `build/jacoco`.
The aggregate counts a line once when either mode reaches it. For rewritten
methods, instruction and branch counts come from the better covered version
of each line. Per-project reports use the current binding mode.

Without `goldberry.coverage.both`, `./gradlew coverage` uses the complete
modes available locally. Rerun both commands after changing sources.
Open `build/reports/jacoco/testCodeCoverageReport/html/index.html`.
CI keeps the HTML and XML as artifacts. Module
coverage floors were removed in
[ADR-0560](../book/src/adr/0560-no-test-compares-a-duration-with-a-bound-and-no-module-has-a-coverage-floor.md).

## 4. CI matrix

See the [verification matrix](verification.md#ci-matrix). Start with the
failed test's check annotation, then read the job log and artifacts for the
matching lane.

### Media and Vector caches

Cache the upstream `*-src` directories with CMake's
`*/src/*-stamp/*-git*.txt` clone records. Regenerate the remaining
build tree on each runner. A new Meson can reject saved configuration
data, and a toolchain update can move headers used by compiled objects.
Keep separate keys for each module, target and sanitizer tree. Check
that a warm build reuses the clones, verifies their commits and runs
configuration with the installed tools.

When changing `goldberry.media.depsDir` or `goldberry.vector.depsDir`,
check both the configuration and installation tasks. Each module tracks
the [CMake cache and Ninja build file](snapshot/adr/0862-native-build-tasks-consume-the-generated-configuration.md).
Switch between two fresh cache locations, then repeat without changing
the location. The switch should rebuild the selected dependencies.
The repeat should leave the installation up to date.
[Cache-switch test](verification.md#media-and-vector-build-inputs) ·
[Meson upgrade replay](verification.md#snapshot-and-qodana-on-fb7fa602) ·
[Native tools](../book/src/adr/0040-find-the-native-tools-by-absolute-path.md)

### Windows CI diagnostics

The Windows build samples Gradle test-worker stacks every two minutes. Look
for `Sampling Gradle workers` in the **Build and test against it** step, which
has a 30-minute timeout. Vector verifies its own workflow artifacts. On
Windows failure it reads the runner's Java Application Error events and
keeps JVM crash reports.
[Windows build](../.github/workflows/windows.yml) · [Vector](../.github/workflows/vector.yml)

## 5. Contributor workflow

[Build and test selection](verification.md#build-and-test-selection)

### Media GPU parity on Linux

[Media GPU parity commands](verification.md#media-gpu-parity-on-linux)

## 6. Repository drift guards

[Repository checks](verification.md#build-and-test-selection)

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

[Qodana gate](verification.md#static-analysis)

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
