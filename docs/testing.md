# Goldberry — Testing Approach

Companion to `ARCHITECTURE.md`, `core-widgets.md`, `content-widgets.md`, `goldberry-design-system.md`. Describes what is tested, how, and what gates a merge.

## 0. Principles

1. **Determinism is a feature under test.** Embedded fonts, CPU rasterization, seeded randomness, and a virtual clock make output byte-stable — so the test suite asserts *exact* results, and any nondeterminism is itself a bug.
2. **Pixels are the assertion for painters.** Line coverage of paint code proves reachability, not correctness; golden images prove correctness. Logic modules get asserted the classic way.
3. **Both execution modes are first-class.** Every suite runs woven (Class-File-API weaver output) *and* in reflection fallback. The two paths must be semantically identical; CI enforces it.
4. **A widget isn't done until it's in the gallery.** The gallery app is simultaneously the demo, the visual-regression corpus, and the accessibility sweep.
5. Test the seams that can break silently: native struct layouts, cascade order, cache invalidation, focus order — not getters.

## 1. Test kinds

### 1.1 Unit tests (JUnit 5)
Pure-logic modules with exact assertions: CSS tokenizer/parser/cascade/specificity, KDL parsing and inflater errors (source positions!), Yoga property mapping, text segmentation (Bidi runs, break candidates), tick labeling (Wilkinson), M4/LTTB aggregation, OKLCH ramps, easing curves, binding path resolution.
**Property-based tests (jqwik)** where round-trips exist. Built today over the chart stack, which is where the invariants are: `Scale` is a bijection (`from(at(v))` is `v`) and order-preserving, `Lttb` returns a subsequence of its input with both ends kept, and `Ticks` produces an ordered labelling consistent with its own `count` and `step` (`SeriesPropertyTest`). KDL parse↔serialize is not among them because there is no serializer to round-trip against.

### 1.2 Widget & interaction tests (headless backend)
The `headless` backend renders to `BLImage` and pumps synthetic events through the normal dispatch path — no display server anywhere.
- **A widget that posts to the UI thread needs a runtime.** `Goldberry.ui()` starts one if nothing has — SDL, and under it `libgoldberry` — so a test outside `:core` that mounts such a widget (every media widget follows its player that way) runs under `@ExtendWith(HeadlessRuntime.class)`, from `:core`'s test fixtures: a `HeadlessBackend` installed before each test and shut down after it, which is the pair `:core`'s own tests write by hand ([ADR-0517](../book/src/adr/0517-a-lane-without-libgoldberry-is-green.md)).
- **Semantics queries, not pixel poking** — roles exist now (§1.7), so `byRole` is a helper over `Described` rather than a subsystem. Tests still find widgets by type and id; converting them is mechanical and has not been done, because a rewrite of every test in the catalog is its own change.
- **Virtual clock:** `clock.advance(160)` steps animations deterministically; tests assert mid-transition frames, enter/exit lifecycle states (`closing` disables input), and reduced-motion collapse.
- **One primary modifier:** every test task runs with `-Dgoldberry.input.primary=ctrl`, so a test that presses `Ctrl+C` is the same test on a macOS runner, where the toolkit itself would answer `Cmd+C` (ADR-0378). `PrimaryModifierTest` holds the pin; what macOS resolves to is `ShortcutTest`'s business, through the pure `resolve(osName, override)` ([ADR-0396](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0396-a-test-presses-the-same-modifier-on-every-desktop.md)).
- Focus-order tests walk Tab/arrow traversal per the `core-widgets.md` keyboard maps.
- Capture UIs test against synthetic sources (color-bar camera, sine/noise/sweep mic) — no hardware in CI.

### 1.3 Golden-image tests
- **Corpus:** the gallery matrix — every widget × every state (rest/hover/active/focus-visible/disabled/checked/invalid) × light+dark × regular+compact density × text scale 100% and 150%. Plus content modules: HTML documents, PDF pages, chart types, animation keyframes.
- **Comparison:** **one** reference set, shared by every platform, compared with a per-channel tolerance of 2/256, a cap of 2% of pixels allowed to differ at all, and one pixel in 100,000 allowed beyond the 2/256 (`GoldenImage`, `Tolerance.RASTER`, ADR-0050, ADR-0630).

  This is the reverse of the obvious design, and the reason is Blend2D: it compiles its rasterizer pipelines at run time with AsmJit, specialized to the CPU it finds — AVX2 on one runner, SSE2 on another, NEON on an Apple Silicon one. Those pipelines agree on what they draw and are *not* required to agree on the last bit of a blended subpixel. Byte-exactness would therefore fail on whichever architecture the goldens were not generated on, and the fix would be per-platform sets: three references that can each rot separately, and three diffs a reviewer has to read to approve one visual change.

  The tolerance does not hide regressions, because it is not an epsilon on the whole image: a colour that changed, a box in the wrong place or text that stopped shaping moves thousands of pixels by tens of levels, and either bound catches it on its own. What the tolerance absorbs is antialiased edges, which is exactly where the pipelines disagree and a small fraction of any frame.
- **Rendered through the shipped API.** `GoldenImage` and the scale sweep call `offscreen.Offscreen` rather than opening a frame of their own, so every golden is also a test of the entry point an application would use to take the same picture (ADR-0284). Wiring that up is what found that the harness had never applied the rebuilds a frame triggers — nine gallery images had been photographing a `masonry` arrangement the running application does not draw.
- **Scale sweep:** a golden pins one scale, and it is 1.0 for almost all of them. Every image that matches is then redrawn at 2× and 1.5× and checked for describing the same picture, with nothing further committed — a second *question* rather than a second set of files (`ScaleInvariance`, ADR-0157, ADR-0162). `-Dgoldberry.golden.scales=false` turns it off.
- **The guide's pictures are goldens too** (ADR-0513): `BookPicturesTest` and `ScreenPicturesTest` in `:example` render every widget's sample and nine showcase screens at 2× in both themes and compare them against `book/src/images/`, through `GoldenImage.assertMatchesAtOneScale(Path, …)`. `-Dgoldberry.golden.update=true` retakes them; the diff in the pull request is the review.
- **Workflow:** failures upload actual/expected/diff triptychs as CI artifacts; intentional changes are blessed with `./gradlew blessGoldens` and reviewed as image diffs in the PR. Goldens live in-repo as PNGs (small, UI-sized); move to Git LFS only if the corpus outgrows ~100 MB.
- **Determinism rules for golden tests:** embedded fonts only, fixed scale factor, virtual clock, seeded RNG, no wall-clock or locale dependence.

### 1.4 Native layer
- **Layout agreement:** jextract bindings are generated per platform in CI; a check asserts struct layouts/offsets agree across platforms (guards Win64 `long` and alignment surprises).
- Superbuild smoke: `libgoldberry` loads, version symbols match pinned dependency versions.
- FFM lifecycle tests: arena closure invalidates wrappers with `IllegalStateException`, `Cleaner` safety net fires under leak simulation.
- **GPU tests (M4, ADR-0475):** tagged `gpu`, left out of `test`, and run by `:native:libgoldberry:gpuTest` (part of `check`) on the JVM's first thread, which macOS's Cocoa needs for a GPU device and a `Test` task cannot give. They need a video driver with a Metal view or a Vulkan surface: the default on a desktop, `-Pgoldberry.gpu.videoDriver=offscreen` for lavapipe on a runner with no display, never `dummy`. They skip without a device; `-Pgoldberry.gpu.required=true` makes that a failure (ADR-0016). `:optional:gpu:gpuTest` and `:optional:media:gpuTest` run the same way; `:media`'s draws decoded video through the GPU layer against CPU present's goldens (ADR-0484). `:optional:media:testWithoutGpu` runs `:media`'s suite again with `:gpu` off the class path, as an application that ships no GPU module (`requires static`). **The ray tracer's tests** (`dev.goldberry.gpu.raytrace`, ADR-0666) need no SDL and run in `:optional:gpu:test`: a Vulkan device with the ray-tracing extensions is found on its own, `-Pgoldberry.raytracing.device=llvmpipe` (or `nvidia`) picks one by name, and they skip without one unless `-Pgoldberry.raytracing.required=true`. Three probes measure what a test cannot assert on shared hardware, and are run on purpose: `:optional:gpu:rayTraceProbe` (a ray-traced scene built and traced with shadows at 1080p and 4K), `:optional:gpu:videoLayerProbe` (the video layer's upload of a 4K picture) and `:optional:media:videoPresentProbe` (a minute of 4K60, made by `optional/media/src/test/fixtures/make-4k60.sh`, in a real window, with the pictures dropped and each thread's CPU time; ADR-0485).

- **Damaged media, and the sanitizer lane (ADR-0656):** `dev.goldberry.media.robustness` feeds every container damaged fixture files (bit flips, overwrites, size fields, shifts, truncation at every header length, noise) and every built-in decoder damaged packets (the same, plus emptied, reordered, repeated and dropped packets, a damaged codec configuration, nonsense timing, flushes between), and holds each to "frames, or a `MediaException`; nothing else, and the reading ends". Deterministic: every round is seeded, and a failure prints its seed. `-Pgoldberry.media.fuzz.rounds=<n>` raises the rounds (8 in `test`), `-Pgoldberry.media.fuzz.seed=<n>` moves the start; tagged `robustness`, so `testWithoutGpu` leaves them out. The **sanitizer lane** runs them, the decoders' tests and the `ffm` tests against `libgoldberry-media` built with AddressSanitizer in every upstream, 48 rounds, as `media.yml`'s `sanitizer` job does on linux-x64:

  ```sh
  ./gradlew :optional:media:nativesBuildAsan            # ~2.5 min the first time, into optional/media/build/media-natives/linux-x64-asan
  ./gradlew :optional:media:sanitizerTest -Pgoldberry.skipNative=true [-Pgoldberry.media.fuzz.rounds=200]
  ```

  The test JVM gets `LD_PRELOAD=$(gcc -print-file-name=libasan.so)` and `ASAN_OPTIONS=detect_leaks=0:handle_segv=0:handle_sigbus=0:handle_sigfpe=0:handle_sigill=0:allow_user_segv_handler=1:detect_stack_use_after_return=0:allocator_may_return_null=1:halt_on_error=1:log_path=optional/media/build/sanitizer/asan` — HotSpot keeps the signals it uses itself, and leak detection would report the JVM. A finding ends the JVM; `sanitizerReport` prints the report from `optional/media/build/sanitizer/` and fails. `SanitizerLaneTest` checks that libasan and the sanitized library are what the process mapped. `-Pgoldberry.media.sanitize=address,undefined` (on both commands) builds and tests a UBSan variant beside it (`linux-x64-asan-ubsan`), every report fatal but the upstreams' own in `optional/media/src/test/sanitizer/ubsan.supp`; GCC's UBSan beside ASan ignores `log_path`, so its report is in the task's output, not under `build/sanitizer/`.

### 1.5 Performance (JMH + frame budget)
- **Benchmarks are a source set of their own**, `src/benchmark/java` in each module, run by `./gradlew benchmark` (or `:<module>:benchmark`) and never by `check`, which only compiles them. They print measurements and assert almost nothing, deliberately: a timing assertion on shared CI hardware fails for reasons that have nothing to do with the code, and ADR-0028 and ADR-0031 both took their numbers this way — measured, written down, and argued about in prose. They used to be test classes tagged `benchmark`; [ADR-0551](../book/src/adr/0551-benchmarks-are-a-source-set-run-one-at-a-time-by-their-own-workflow.md) moved them out of the test tree, so no tag can be forgotten and no test task can run one.
- **One at a time.** Every module's `benchmark` task holds one shared build service with a single slot, so two never run together whatever `org.gradle.parallel` says: two measured at once measure each other, which is how `FrameBudgetBenchmark`'s style row read 20 ms beside a parallel build and 3.6 ms alone.
- **Their own workflow.** `.github/workflows/benchmarks.yml` runs the lane — compile first, then `benchmark`, then JMH — on request from the Actions tab (with an optional `--tests` filter) and when `nightly.yml` calls it. Nightly calls it only when master has moved since the last nightly that did any work; nothing else runs a benchmark (`BenchmarkLaneTest`).
- Hot seams covered: shaping and the paragraph cache, Yoga measure upcalls, binding schemes (woven against reflective), and `FrameBudgetBenchmark`'s scripted scenarios on the headless backend.
- **`TextAreaFrameBenchmark`** (`:widgets`) types one character per frame into a 2 kB, a 50 kB and a 500 kB note and reports each stage of the frame. It is the measurement `docs/gaps.md` G44 asked for, kept so the next person can re-run it: `./gradlew :widgets:benchmark --tests '*TextAreaFrameBenchmark*'`. Its numbers are in ADR-0388.
- **A cost is guarded by a count, never by a clock.** `TextAreaKeystrokeCostTest` is the pair to that benchmark and runs in `check`: it asserts that typing into a 500 kB note shapes and draws about what typing into a 2 kB note does — in characters, which is the same number on every machine. A wall-clock budget is not; `FrameBudgetBenchmark`'s style row reads 3.6 ms alone and 20 ms under a parallel Gradle.
- **A keystroke in a preview:** `:html`'s `MarkdownFrameBenchmark` types into a 2 kB, a 50 kB and a 500 kB note bound to a `markdown-view` inside a `scroll`, and reports build / style / layout / raster per keystroke. It carries a **control row** — md4c timed on its own, which is the same code whatever the view does — so two runs whose parse times disagree are two runs on two differently loaded machines and their other rows should not be compared. The numbers it took are in [ADR-0389](../book/src/adr/0389-a-block-nobody-typed-in-keeps-its-widget.md); what it measures is asserted as *counts* by `BlockReuseTest` — blocks built, blocks kept, paragraphs shaped — because a count says the same thing under a parallel build and a millisecond does not (§0.5).
- **`BindingBenchmark`** (`:example`) prices the binding schema before and after ADR-0125, and its last row times the showcase's own `app.click` through the registry. It runs nightly only, so the two names it resolves are resolved under `check` by `ShowcaseActionsTest.theRoadsClickCounts` — a benchmark's scaffolding is not exempt from `check`, only its measurement is ([ADR-0397](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0397-a-benchmarks-names-are-resolved-under-check.md)). Compiling the benchmark source set under `check` is the same rule one step further.
- **The whole inventory**, because a benchmark nobody knows about is a measurement nobody re-runs. `BenchmarkLaneTest` fails on a class under `src/benchmark/java` named `*Benchmark` or `*Probe` that this table does not list:

  | Benchmark | Module | What it prices |
  |---|---|---|
  | `PaintBenchmark` | `:core` | Painting a frame, and what Blend2D's workers do to it |
  | `TextBenchmark` | `:core` | The text path — shaping, the paragraph cache, wrapping |
  | `EditorKeystrokeBenchmark` | `:core` | One keystroke into a 2 kB, a 50 kB and a 500 kB editor document; `EditorDocumentTest` is its count |
  | `FrameBenchmark` | `:widgets` | A frame of a real widget tree, split by stage |
  | `DeepTreeStyleBenchmark` | `:widgets` | A 50-, 100- and 200-deep tree's first frame and a middle ancestor's hover, against the catalog's sheets (ADR-0502) |
  | `TextAreaFrameBenchmark` | `:widgets` | One keystroke into a 2 kB, a 50 kB and a 500 kB note (ADR-0388) |
  | `AxisLabellingBenchmark` | `:widgets` | One numeric and one time-axis labelling, against a third of a frame |
  | `MarkdownFrameBenchmark` | `:html` | The same keystroke through a `markdown-view`, with an md4c control row (ADR-0389) |
  | `PlaneCopyBenchmark` | `:media` | Copying and converting a 4K picture's planes, against a picture's time at 60 fps |
  | `DemuxBenchmark` | `:media` | Every packet of a one-second clip read out of memory by the Java containers, as packets a second |
  | `BindingSchemeBenchmark` | `:weaver` | The two ways of binding a model, against each other |
  | `BindingCodegenBenchmark` | `:weaver` | Whether a jar should generate its binding rather than reflect |
  | `DowncallBenchmark` | `:natives` | One foreign call, held both ways |
  | `ModifierPollBenchmark` | `:natives` | The per-event modifier poll |
  | `BindingBenchmark` | `:example` | The binding schema before and after ADR-0125, and the showcase's own names |
  | `FrameBudgetBenchmark` | `:example` | A frame of the real application, stage by stage and resolution by resolution |

  And the **probes**, `main` classes beside them that open a real window or device and are run by a task of their own, by a person:

  | Probe | Task | What it measures |
  |---|---|---|
  | `GpuPresentProbe` | `:native:libgoldberry:gpuPresentProbe` | Window-surface and composited present, and the swapchain switch |
  | `GpuVideoProbe` | `:optional:gpu:gpuVideoProbe` | A composited frame with a 4K video layer under the UI |
  | `VideoLayerProbe` | `:optional:gpu:videoLayerProbe` | The video layer's upload of a new 4K picture each frame |
  | `UploadPathProbe` | `:optional:gpu:uploadPathProbe` | Painting into heap and mapped upload memory, and 1%, 10% and 100% of a 1080p and a 4K frame uploaded staged and in place, with the in-place gate for the driver (`docs/zero-copy-tiles.md`, phase 0); the benchmark lane runs it on lavapipe, Windows and macOS |
  | `RayTraceProbe` | `:optional:gpu:rayTraceProbe` | Building a 132,000-triangle ray-tracing scene, and tracing it with shadows at 1080p and 4K, records copied out; `-Pgoldberry.raytracing.device=llvmpipe` for lavapipe |
  | `VideoPresentProbe` | `:optional:media:videoPresentProbe` | A minute of 4K60 video in a window: dropped pictures and CPU time |
  | `AudioDriverProbe` | `:optional:media:audioDriverProbe` | Playback through SDL's PulseAudio and PipeWire drivers: pull sizes, the sink's clock against the wall clock, and with `-Pgoldberry.probe.monitor=<sink>` a click loopback through the sink's monitor (a `LoopbackRecorder` process that always records through PulseAudio), which says how late each click is heard after the sink's clock. Needs a `libgoldberry` built with PipeWire (`docs/camera-and-mic.md`, D8) |

  `FrameBudgetBenchmark` was `FrameBudgetTest` until 2026-10-03, and joined this table on 2026-09-18 rather than being written for it. It asserted per-stage wall-clock budgets under `check` — against the rule three paragraphs up, and against its own history: 3.6 ms for the style row alone and 20 ms for the same row under a parallel Gradle. Its budgets now have room and are written against the defect each one guards ([ADR-0552](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0552-a-clock-bound-has-room-and-stops-short-of-the-defect.md)). What `check` is owed in its place is the counting pair, the way `TextAreaKeystrokeCostTest` is the pair to `TextAreaFrameBenchmark`; the class doc says so.

- **No test compares a duration with a bound** ([ADR-0560](../book/src/adr/0560-no-test-compares-a-duration-with-a-bound-and-no-module-has-a-coverage-floor.md), superseding [ADR-0559](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0559-the-tests-that-read-a-wall-clock-run-in-a-lane-of-their-own.md)'s lane the day after it was built). The tests that read a wall clock -- `SdlAudioSinkTest` against the dummy device, `HttpIOTest`'s timeouts, `NetworkPlaybackTest.closeWhileOpening`, `HeadlessBackendTest`'s pump -- assert what holds however the machine schedules them: a read gives up with the timeout's exception, a queue never rises with nothing written, a close returns. Where the defect is a wait that would never end, the wait is set longer than the test's own `@Timeout`, which is the hang guard every test has, so the defect fails there and a loaded machine fails nothing. The assertions that were only a figure -- the drain rate at 4x, SDL's per-pull latency, a count of readings -- are gone; a figure is a benchmark's to measure. There is no `@WallClock`, no `wallClockTest`, and no retry on any test task: the wall-clock lane and `org.gradle.test-retry` were taken out with the bounds. A delay that goes through `EventLoop.after` is driven, not slept past: `TestClock` is a clock the test moves, `DrivenRuntime` (test fixtures) starts the launcher over it with `afterTheNextPump`, `elapsed` and `afterTheFirstFrame` as the steps, and `TooltipTest`, `PopupLifecycleTest` and `ContextMenuSelectsTest` read exact times where they slept. `docs/flaky-tests.md` is the ledger.

- **JMH is wired on `:core`**, where the hot seams that are pure logic live. `CascadeBenchmark` resolves one element against a six-rule sheet: **0.476 ± 0.067 µs/op**. It is a source set (`src/jmh`) with forks, warm-up and a blackhole, so the number is not an artifact of the JIT specialising the loop away — which is what JMH adds over the `benchmark` task, and the only reason to run both.

### 1.6 Dual-mode & native-image lanes
- Full suite twice per PR: reflection-fallback (the default, which is what a jar does) and woven (`-Pgoldberry.nativeImage=true`, which is what a native image does — ADR-0155). Two invocations rather than two tasks, because weaving rewrites the compiled classes in place and one build cannot hold both forms. Coverage survives the split: the exec file is named for the mode and the report reads every file it finds.
- Native-image lane (nightly + release): build the gallery with GraalVM on all three OSes, run a scripted smoke (launch, render reference screens, compare goldens, exit). JVM lanes measure coverage; the native lane proves AOT viability — it contributes no coverage by design.
- **Two checks read the repository rather than the JVM**, because what they are looking for is invisible to a passing suite. `DeclaredResourcesTest` holds every file under `src/main/resources` to a native-image glob, after a user clicked a tab in a Windows image and got `canvas-sample.qoi is not on the classpath` (ADR-0160). `OpenResourcePackagesTest` holds each resource package to an `opens` naming the toolkit module that reads what is in it — `:core` for a stylesheet, `:widgets` for an image — because JPMS encapsulates resources **only on the module path**, and this suite runs on the class path where everything is visible to everything ([ADR-0395](../book/src/adr/0395-a-resource-is-opened-to-whoever-reads-it.md)). A screen whose picture nothing can read renders perfectly in a golden test and is blank in the application.

### 1.7 Accessibility & design-system checks
- Contrast: every semantic text/surface token pair validated ≥ 4.5:1 (3:1 large) in both themes, including the frost worst-case floor — plain unit tests over the token tables.
- **The catalogue sweeps read the registry, not a list.** `WidgetParityTest`, `ImmutabilityTest` and `ChainingTest` walk `Widgets.inflater().registered()` — all 72 widgets — through a test-scope `CatalogMarkup` that supplies, per type, the *arguments* the §13 widgets refuse to exist without. They enumerated 24 names until the 2026-09-18 review counted them, so everything under `form`, `panel`, `menu`, `nav`, `overlay` and `data` was outside all three. `WidgetParityTest` is 203 tests now rather than 40. What the widening found is written in `review-2026-09-18-fixes.md`; the two widgets it has to exempt are exempt **by name, with the reason**, and each sweep has a `theExemptionsAreLive` test so an exemption cannot go stale or start passing unnoticed.
- Semantics completeness: **built**. `Semantics` (a `Role` and an accessible name) is implemented by all 30 focusable widgets in the catalog, and `SemanticsSweepTest` reads the source tree and fails on any focusable widget that does not. The name half is not a rule — a `text-input` is named by its `field`, a divider has a position rather than a name — so those return null with the reason written at the override, and the widgets that *do* carry a label are asserted to expose it.
- GDS conformance: gallery renders at 150% text scale must not clip (golden + overflow assertions); spacing values are asserted against the legal ramp where computable.

## 2. Architecture & static analysis gates

- **ArchUnit** (`BoundaryTest`, `DeterminismTest`): a raw `MemorySegment` never leaves `:natives`; `:common` depends on nothing of Goldberry's; `:core` never reaches its own catalog; a widget never imports a backend or opens a window; and nothing in the deterministic layer reads a clock, a random source, the default locale or the default time zone.

  Not built: "nothing outside `theme` references raw Nord constants". The colours live in `nord-dark.css` and `nord-light.css` and reach code only through `var(--gb-*)`, so there is no constant to reference and nothing for a rule to catch. The equivalent check — no literal colour in a painter — needs to read int literals, which ArchUnit does not do.
- **Blocking at compile:** Spotless (palantir-java-format, all 919 files), Error Prone, NullAway. JSpecify is adopted everywhere NullAway runs: NullAway is in `OnlyNullMarked` mode, so an unannotated package would be invisible to it, and since [ADR-0497](../book/src/adr/0497-every-package-says-what-it-is-and-is-null-marked.md) every package of every module under the conventions is `@NullMarked`. `PackageInfoTest` (build-logic) fails on a package with no `package-info.java`, one with no doc comment, or one NullAway cannot see. The build-time tools (`:assets`, `:weaver`, `build-logic`) run no Error Prone, and their `package-info` files document without marking.
- **Blocking after triage:** PMD, with a hand-picked ruleset in `tooling/config/pmd/ruleset.xml` — PMD's defaults are a style guide, and this codebase's comments are prose and its painters are long because a rasterizer step is long. SpotBugs is not wired: two overlapping bytecode analysers is a second report to triage for the same findings.

  **`module-info.java` is excluded from PMD on purpose.** PMD's Java grammar takes at most one modifier on a `requires` directive, and every module here declares `requires transitive static org.jspecify` — both, which the JLS has allowed in either order since Java 9. PMD 7.19 and 7.20 both stop at the second one, so every module descriptor was reported as a `ParseException` and analysed by nothing. A descriptor has no resource to leak and no string built in a loop, so the ruleset has nothing to say about it; the exclusion says that where a stack trace in every report did not ([ADR-0398](../book/src/adr/0398-the-build-declares-what-it-actually-writes.md)).
- **The published javadoc is a gate, not a release step.** `check` depends on `javadoc` in every module `goldberry.publish` applies to, with doclint on less the `missing` group ([ADR-0343](../book/src/adr/0343-the-published-javadoc-is-linted.md)), so a rotted `[link]` fails the Linux, macOS and Windows Java jobs about four minutes in. It used to fail nowhere until `publish.yml`'s last step — thirteen minutes in, and partway through an upload that had already put three modules on Central ([ADR-0405](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0405-check-generates-the-published-javadoc.md)). `:assets` and `:weaver` are build-time modules, are not published, and are not linted; both have `reference not found` errors that a decision to publish either would have to clear.

  A link to a member of the type the comment sits on is `[#member]`. A link that names a type must spell a member that type really declares — the failure that prompted this was `[ChartSpec#fill]` on `line-chart`, whose `fill` is declared on the chart precisely because `ChartSpec` has none.
- **The prose is formatted too.** `./gradlew checkMarkdown` fails on trailing whitespace or a missing final newline under `docs/`, `book/` and the top level, and `./gradlew formatMarkdown` fixes it. Two root tasks rather than a spotless step, for the reasons in ADR-0398 — a spotless `target` resolves against the project that declares it, and the step that used to live in the conventions plugin had never matched a single file.
- **Advisory dashboards:** CodeQL runs on pull requests, default-branch pushes and a weekly schedule. Qodana Community for JVM (`qodana.yaml`, `qodana.yml`) has been connected to Qodana Cloud since 2026-09-30. Its gate checks new critical and high-severity findings against `tooling/config/qodana/baseline.sarif.json`. The Codecov step in `linux.yml` runs when its secret is set. See §7.

  **CodeQL's first triage is ADR-0341.** The first scheduled scan (2026-09-14, CodeQL 2.27.0) found 184 things; the 4 security and 12 real correctness ones are fixed, the `ignored` bindings became JDK 22's `_` (which CodeQL does not read yet, so those 68 stay), and every finding that stays is in the ADR's table with its reason. The second triage (2026-09-30, `docs/static-analysis-plan.md`) fixed what was new and real and added the rest to the same table: a local re-run then had 308, every one a kind the table answers. The third (2026-10-03, `docs/codeql-2026-10-03.md`) fixed three and left 352.

  **Four queries are excluded since 2026-10-03** ([ADR-0548](../book/src/adr/0548-four-codeql-queries-that-only-report-false-positives-are-excluded.md)). `tooling/config/codeql/goldberry.qls` is `security-and-quality` less `local-variable-is-never-read`, `unused-parameter`, `internal-representation-exposure` and `missing-case-in-switch`: 315 of the 352, every one a false positive three triages read site by site, and each query's real case caught by a blocking check (Error Prone's `UnusedVariable` and `MissingCasesInEnumSwitch`, `ImmutabilityTest`). That triage left 37 findings, each answered in ADR-0341's table. Tests stay in the scan.

  **Reading the alerts needs a token, so the scan is reproducible without one.** The code-scanning API refuses anonymous reads even on a public repository and the job log does not list findings. The same CLI and suite file (`tooling/config/codeql/goldberry.qls`, which `codeql.yml` names too) run locally in about six minutes:

  ```sh
  # Run in a clean checkout with JDK 25. Match the bundle version in the CI job log.
  curl -fsSL -o codeql.tar.zst https://github.com/github/codeql-action/releases/download/codeql-bundle-v2.27.6/codeql-bundle-java-linux64.tar.zst
  tar --zstd -xf codeql.tar.zst      # -> ./codeql/codeql
  codeql/codeql database create /tmp/gb-db --language=java-kotlin --source-root=. \
      --command="./gradlew compileJava compileTestJava -Pgoldberry.skipNative=true --no-daemon --no-build-cache"
  codeql/codeql database analyze /tmp/gb-db tooling/config/codeql/goldberry.qls \
      --format=sarif-latest --output=/tmp/gb.sarif
  ```

  The SARIF's `runs[0].results[]` is what the dashboard shows; filter `locations[0].physicalLocation.artifactLocation.uri` to `git ls-files`, since a local tree also holds `native/libgoldberry/.deps`.

## 3. Coverage

- **JaCoCo** per module (toolVersion pinned latest for JDK 25 class files) + Gradle `jacoco-report-aggregation` for one project-wide XML/HTML.
- **Merged across modes:** execution data from woven and fallback runs feed one report — a line is uncovered only if neither mode reaches it.
- **Exclusions:** weaver *output* classes (no source mapping) excluded from reports; `natives` bindings module excluded from gates (its real test is layout agreement); the weaver *module itself* is covered normally.
- **No gates.** There is no `jacocoTestCoverageVerification` rule in any module since 2026-10-04 ([ADR-0560](../book/src/adr/0560-no-test-compares-a-duration-with-a-bound-and-no-module-has-a-coverage-floor.md)). There were: `:core` at 80% line / 68% branch, `:widgets` and `:html` at 87% / 71%, `:emoji` at 70% / 50%, `:media` at 86% / 74%, each a ratchet set four points under a measured value, run on the linux-x64 legs alone (ADR-0338, ADR-0552, ADR-0559). The figure still moved with which tests a machine ran, and `:media`'s read 0.87 against 0.88 on one runner and over it on three for the same commit. Coverage is a report now, read by a person.
- **Codecov** for PR diff coverage — wired, guarded, not yet connected (§7).
- **PIT (pitest)** nightly over the logic packages, run through PIT's own command line rather than `gradle-pitest-plugin`, which reads `reporting.baseDir` and so cannot be applied on Gradle 9. It completes where the test runtime is plain and its coverage minion dies where the tests run on the module path (§6).

## 4. CI matrix

What the workflows actually do. Every lane below exists; the column that used to
be aspirational is now §6's business.

| Lane | Workflow | Trigger | Contents |
|------|----------|---------|----------|
| fast | `linux.yml` (`java` job) | PR, and every push through `snapshot.yml` | `./gradlew build checkLicenses checkMarkdown -Pgoldberry.skipNative=true` — Spotless, Error Prone, NullAway, PMD, ArchUnit, unit + widget tests, every test that needs the library skipping. Then the suite again woven, then the aggregate coverage report and the Codecov upload |
| per-OS | `linux.yml`, `macos.yml`, `windows.yml` (`natives`, `verify`) | PR, and every push through `snapshot.yml` | The superbuild, the glibc floor check, layout agreement across platforms, and the whole `:core`/`:widgets`/`:html` suite against the real library — including every golden image, since Blend2D JITs its pipelines per CPU — then the GPU tests on lavapipe and, on linux-x64, the example's tests |
| showcase | `showcase.yml` | `v*` tag, or by hand | Each GraalVM native image runs `--verify-native-libraries` and must present 300 frames while resizing (`--resize=1580x1100`). The step summary reports frame timings on all three platforms and the startup timeline on macOS (ADR-0342, ADR-0452, ADR-0750, ADR-0753). On a tag, the images are attached to the draft GitHub Release (ADR-0337, ADR-0340). The example's tests against a built library run on `linux.yml`'s linux-x64 verify leg on every push |
| advisory | `codeql.yml`, `qodana.yml` | Both on PR and default-branch pushes. CodeQL also runs weekly. | CodeQL security and quality queries. Qodana gates new critical and high-severity findings against its baseline. |
| nightly | `nightly.yml` | 03:40 UTC | PIT mutation testing, the benchmarks, and coverage over both binding modes |
| snapshot | `snapshot.yml` → `publish.yml` | push to master | Every OS, then one upload of every module and all four classifier jars as `-SNAPSHOT` to Central (ADR-0334) |
| release | `release.yml` → `publish.yml` | `v*` tag; dispatch rehearses | The same chain as a signed release to a Central Portal deployment, after the licence check (ADR-0333, ADR-0334) |

**A failure names itself.** On a runner, every failed test and the build's own failure become check-run annotations (`build.ci` in build-logic, ADR-0338), which the public API serves where a job log needs a login.

**Goldens are on every PR, not on a `full` label.** They are the assertion for
painters (§0.2), so gating them behind a label would mean the check that matters
most runs least. What is on the nightly lane instead is everything whose answer
is a number to read rather than a gate to pass.

## 5. Contributor workflow

`./gradlew check` = the fast lane locally (formatting auto-applied, blocking analysis, both-mode tests, linux goldens if on linux — otherwise golden tests compare against the platform's set or skip with a notice). Golden updates: run `blessGoldens`, commit the PNGs, explain the visual change in the PR. New widgets must arrive with: spec (core-widgets format), GDS metrics row, gallery pages, semantics assertions, and goldens — per the GDS §5 governance rule: before code review, not after.

**A test that paints must skip without the library.** The Java-only CI jobs build with `-Pgoldberry.skipNative=true`, so a `:core` test that rasterizes (a golden, or a window whose paint handler runs) calls `RendererRequirement.enforce()` first; a `:media` picture golden reads its PNG in `java.base` for the same reason, because the Media lane has the codec library independently of the UI rasterizer ([ADR-0517](../book/src/adr/0517-a-lane-without-libgoldberry-is-green.md)). To check a change the way those jobs will, point the library at nothing and run everything: `./gradlew test --continue -Dgoldberry.native.library=/nonexistent/libgoldberry.so`. Failures there are this defect; skips are correct ([ADR-0357](../book/src/adr/0357-a-test-that-paints-asks-for-the-library-and-a-download-asks-twice.md)).

## 6. What is built

This section tracks the gap between the plan above and the repository. It is the
same discipline `docs/status.md` applies to the toolkit: a plan with no
status beside it reads as a description of what exists.

### Built

- **§1.1 property-based tests.** jqwik, over the three pieces of the chart stack
  that have invariants rather than answers — `Scale` is a bijection, `Lttb`
  returns a subsequence with both ends kept, `Ticks` produces an ordered,
  internally consistent labelling (`SeriesPropertyTest`).
- **§1.2/§1.3/§1.4 predate this document**: the headless backend, the virtual
  clock, `GoldenImage` with its scale sweep, and the native layout probe.
- **§0.1 determinism, enforced and with no exceptions.** `DeterminismTest` bans
  clocks, randomness, default locale and default time zone in the layer whose
  output is asserted exactly. The three typeahead sites that used to be
  allow-listed now read `Host.clock()`, so `TypeaheadClockTest` asserts a timeout
  by advancing a virtual clock instead of sleeping through it.
- **§1.3/§5 `blessGoldens`**, per module and at the root.
- **§2 ArchUnit.** `BoundaryTest` asserts `ARCHITECTURE.md` §2's arrows and
  §3.1's FFM boundary — seven rules the module graph cannot state.
- **§2 Spotless with palantir-java-format**, over **all 919 Java files**, no
  exclusions. Plus `removeUnusedImports` and an import order that keeps static
  imports first, where the tool's own default would have moved them last.
- **§2 Error Prone + NullAway**, blocking on `src/main`. NullAway runs in
  `OnlyNullMarked` mode, and **34 of 93 packages** have opted in, carrying 240
  `@Nullable` annotations that document nullness the code already had. A `return
  null` added to a marked package fails the build.
- **§2 PMD**, eight hand-picked rules in `tooling/config/pmd/ruleset.xml`, on `src/main`
  only.
- **§2 SpotBugs**, on `src/main`, at max effort. **Reports, does not gate**: the
  triage §2 asks for has not happened, and 146 findings appearing as a red build
  nobody caused is how an analyser gets switched off. 78 of them are
  `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` — the defect class NullAway blocks on
  in a marked package and cannot see in the 60 that are not marked yet, which is
  a good argument for finishing that sweep.
- **§1.5 no clock bound under `check`** (2026-10-04): `TooltipTest`,
  `PopupLifecycleTest` and `ContextMenuSelectsTest` on the `TestClock`; every
  other duration bound deleted, and the wall-clock lane, `@WallClock` and the
  retry plugin that had held them for a day taken out with them (ADR-0560).
- **§1.5 JMH** on `:core`, alongside the `benchmark` task rather than instead of
  it.
- **§1.7 semantics.** `Role`, `Semantics`, 30 widgets, and a sweep that reads the
  source tree — verified non-vacuous by removing a role and watching it fail.
- **510 broken ADR links repaired.** Every relative `.md` link from Java source
  into the book resolved to nothing — the `../` depths had been wrong since they
  were written — and the book is built and published by nothing, so there was
  nowhere else for them to point. They are now the plain reference they always
  effectively were, which is also what let the formatter reach every file.
- **§4's lanes.** `nightly.yml` (PIT, benchmarks, both-mode coverage),
  `qodana.yml` and the Codecov step, both guarded on their secrets; Qodana's
  has been set since 2026-09-30.
- **§3 JaCoCo**, per module and aggregated, genuinely **merged across binding
  modes**: the exec file is named for the mode, so a reflective run and a woven
  run leave two files and one report reads both. Floors on `:core` and
  `:widgets` are ratchets set from measured values.
- **§1.6 dual-mode CI.** `linux.yml` runs the suite reflectively and again with
  `-Pgoldberry.nativeImage=true`, then uploads the aggregate report.
- **§2 CodeQL**, weekly, on default-branch pushes and on pull requests (`codeql.yml`), and its first
  triage: 184 findings read, 4 security and 12 correctness ones fixed, the
  rest answered in code or on the record (ADR-0341).
- **§3 PIT**, a `pitest` task per module, running to completion over the logic
  packages: `:core` kills 1597 of 2145 mutations (**74%**) and `:widgets` 1419 of
  1558 (**91%**).

### Deliberately narrowed

- **Nothing is excluded from the formatter now**, and the way that was reached
  is worth keeping. palantir 2.97.0 mishandles JDK 23+ `///` markdown javadoc:
  when a line cannot fit at its indentation it wraps the content onto a new line
  *without* re-emitting the `///`, so the comment becomes a statement and the
  file stops compiling. Run over the whole tree it wrote 11 corrupted files and
  80 compile errors to disk before reporting anything, and `formatJavadoc(false)`
  does not prevent it — the step treats `///` as a line comment, which that flag
  does not govern.

  Nineteen files were excluded for a week. What they had in common was a token
  the formatter could not place: an ADR link whose URL was a relative path ninety
  characters long. Those links turned out to be broken — 510 of 511 — so the fix
  was not a concession to the tool but a repair the tool found. The 59 doc lines
  still over 100 characters afterwards were re-wrapped at word boundaries,
  changing no word and skipping code fences, tables and box drawing.
- **The unused-import remover is taught about `///`.** palantir's Spotless step
  always removes unused imports, and its remover — like google-java-format's
  behind `removeUnusedImports()` — reads `/** */` Javadoc but never `///`. An
  import used only by a doc link such as `[ActionRegistry]` therefore looked
  unused and was deleted: the file still compiled and the link quietly stopped
  resolving. `spotlessCheck` failed that way across five modules. The palantir step
  now runs wrapped in `KeepDocReferencedImports` (build-logic), which puts back
  any import it dropped that a `///` comment still refers to; an import nothing
  refers to is still removed, and the separate `removeUnusedImports()` step is gone.
- **`ReferenceEquality` is off**, and `CloseResource` is out of the PMD set. Each
  was wrong every time it fired — the first on the thread-confinement check
  eighteen files make, the second on 47 sites where an owner holds a closeable
  and closes it in its own lifecycle (ADR-0043). A gate that is never right
  teaches people to skip the report.
- **`:natives` has Error Prone off**: it is hand-written FFM bindings, and the
  plugin throws rather than reports on `Blend2dContext`. Its contract is the
  layout probe, which is the same argument §3 uses for keeping it out of the
  coverage gates.

### Not built, and what each is waiting on

- **The AccessKit bridge — on hold, and no milestone owns it**
  ([ADR-0440](../book/src/adr/0440-the-accessibility-bridge-is-on-hold-and-the-semantics-tree-stays.md)).
  `Semantics` is the *data* a bridge needs — a role and a name, which is the
  shape of an AccessKit node — and no platform API is touched. Exporting it to a
  screen reader is not scheduled. **§1.7's sweep is unaffected and is the point**:
  it asserts that every interactive node in the gallery has a role and a name,
  which is worth having whether or not anything reads them, and it is the reason
  the data stays in the tree.
- **`byRole` in the tests.** The roles exist; converting the catalog's tests from
  `Described.of(tree, Button.class)` to a role query is mechanical and is its own
  change.
- **JSpecify on the remaining 59 packages.** 34 are marked and checked. What is
  left is not more of the same work: the mechanical half is done — a method that
  already returned null now says so — and every package still unmarked has at
  least one finding that is *behavioural*. A dereference that needs a real null
  check, or a parameter contract somebody has to decide. `tooling/tools/nullness/` is the
  machinery: `adopt.py` marks a module, annotates what the compiler can prove,
  and unmarks whatever still has a finding, so re-running it after a package is
  fixed by hand costs nothing.

  **This is where automation tops out, and the second attempt proved it.** A
  parameter annotator was added — it reads "passing @Nullable parameter 'X'" at
  the *call*, resolves the callee, and annotates the right parameter — and it
  applied 72 more annotations for a net gain of **one** package. Every remaining
  finding is behavioural: a dereference needing a real null check, or an overload
  whose contract somebody has to choose. A hundred of those are left, and they
  are an afternoon of reading rather than another tool.
- **Codecov is wired but not connected.** It needs a token this repository
  does not have, and the step is conditional on it, so it fails nothing in the
  meantime. Qodana is connected (§7).

### Two diagnoses that were wrong

PIT produced a `:core` mutation score of 18% against 95% line coverage, and this
document reported that as the finding §3 exists for — lines that run and assert
nothing. It was not a finding. PIT was mutating the **tests**: they live in the
same packages as the code they cover, so `--targetClasses` matched them, and a
mutated assertion survives by construction because nothing is checking the
checker. Two thirds of the mutants were test code.

Excluding by name does not work here — `*Test` misses
`CssParserTest$Declarations` and `*Test*` would exclude `HitTest`, which is real
code. `--mutableCodePaths` is the right tool, and it takes the **jar** as well as
the classes directory: `modularity.inferModulePath` puts the module on the test
path as an archive, so a classes-directory entry alone matches nothing and PIT
reports "0 mutation test units" rather than a misconfiguration.

The real numbers are 74% and 91%. The lesson is the same one below: a number a
tool hands you is not a measurement until you know what it measured.

### One diagnosis that was wrong

PIT's coverage minion was dying with `UNKNOWN_ERROR`, and this document said the
cause was the module path — that PIT forks a JVM running everything on the
classpath while these tests run on the module path. That was a guess dressed as
a finding, and it was wrong.

Turning PIT's own verbose logging on gave the real one in two lines:
`JUnitException: TestEngine with ID 'junit-jupiter' failed to discover tests`,
raised from `DefaultLauncher` — a **JUnit Platform 1.x** class. This project is
on JUnit 6. `pitest-junit5-plugin` 1.2.1 is built against Platform 1.9, and 1.2.3
is the version that copes. It is a one-line change to a dependency, and it took
a week of being described as an architectural incompatibility because nobody
asked the tool what had actually happened.

### Two failures worth keeping

Both were silent, and both were found by reading output rather than exit codes.

- The PMD ruleset **did not load** for its first two revisions — an XML comment
  cannot contain `--`, and PMD 7 had removed a rule I named. Each time PMD
  printed `Cannot load ruleset` to stderr and then passed with no rules at all.
- **Two files carried a javadoc reference split across two lines**, `[` on one
  and the target on the next: `TourState.java` and `Blend2dContext.java`. Each
  crashed a Java parser with a bare `NoSuchElementException` — Error Prone's on
  one, palantir's and Spotless's on both — and none of the three said why. They
  are the reason `:natives` has Error Prone disabled and the reason
  `removeUnusedImports` was switched off for a while; both are fixed, and both
  were one-line edits once the cause was visible.

## 7. Connecting Qodana and Codecov

Both are wired, and each needs one secret. Until it exists the job skips rather
than fails — an analyser nobody has connected should be silent, not a red cross
on every pull request. Qodana's exists (2026-09-30); Codecov's does not yet.

### Codecov — PR diff coverage

Everything in the repository is done: `linux.yml` builds one aggregated JaCoCo
XML across both binding modes and has the upload step, guarded on the secret.

1. Sign in at <https://codecov.io> with the GitHub account that owns the repo and
   add `digitalsmile/goldberry`.
2. Copy the **repository upload token** it shows you.
3. Add it as an Actions secret named `CODECOV_TOKEN`:
   *Settings → Secrets and variables → Actions → New repository secret*.
   A public repository can upload tokenless, but it is rate-limited and fails
   opaquely on forks; the token is worth the two minutes.
4. Nothing else. The next push to `main`/`master` uploads
   `build/reports/jacoco/testCodeCoverageReport/testCodeCoverageReport.xml`
   under the `jvm` flag.
5. Optional: add the badge to `README.md`. Codecov gives you the markdown; the
   design system's green is `#A3BE8C` if you want it to match.

**What you will see first.** Around 84% line and 72% branch overall. Do not read
that as a target to raise: more than half of `:core` is painters, where §0.2 says
line coverage proves reachability and the goldens prove correctness. The number
worth watching is the **diff** coverage on a pull request.

**`fail_ci_if_error` is false** on purpose. Coverage reporting is a dashboard,
and an upload that failed because a third party was down is not a reason to block
a merge.

### Qodana — IntelliJ's inspection set

The profile, the exclusions and the quality gate are in `qodana.yaml` at the
repository root, so they are reviewed as code rather than configured in a web
form nobody can diff. **Connected on 2026-09-30**, on Community for JVM, which is
free and needs no licence.

- **The linter** is `jetbrains/qodana-jvm-community:2026.1`, the release the
  workflow's `JetBrains/qodana-action@v2026.1` is, so a local run and CI inspect
  with the same IntelliJ. `projectJDK: "25"`; the linter imports the Gradle
  build itself, inside its container, so the workflow installs no JDK and
  compiles nothing.
- **The token.** Qodana Cloud's onboarding stores it as
  `QODANA_TOKEN_2096098759`; the workflow also accepts `QODANA_TOKEN`, the name
  this section used to give. The onboarding also opens a pull request that
  replaces `qodana.yaml` with its own (the `recommended` profile and the paid
  licence audit, `CheckDependencyLicenses`, which CE does not have) and adds a
  second workflow. Both were undone: the file here is the reviewed one, and
  `qodana.yml` is the only workflow.
- **The profile** is `tooling/config/qodana/profile.yaml`: `qodana.starter` with
  `unused` on at weak-warning severity, a list of owned resource types
  `AutoCloseableResource` leaves alone, and one style opinion off. Each change
  says why beside it
  ([ADR-0498](../book/src/adr/0498-qodana-reads-a-reviewed-profile-and-a-bound-value-may-be-null.md)).
  What the build reaches only by reflection or weaving (every catalogue
  `inflate`, every `@Bind` and `@Action` member) carries
  `@SuppressWarnings("unused")`, and `ReflectiveEntryPointsTest` fails on one
  that does not
  ([ADR-0547](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0547-a-member-reached-by-reflection-says-so-to-qodana.md)).
  The entry points in `.idea/misc.xml` stay for the IDE; CI stopped honouring
  them at the namespace move. A false positive is suppressed where it is, with
  the reason beside it, and never in the profile.
- **The baseline** is `tooling/config/qodana/baseline.sarif.json`, passed as
  `--baseline`. It is the SARIF of the run after the 2026-09-30 sweep
  (`docs/static-analysis-plan.md`), with the rule catalogue dropped (Qodana
  matches findings by fingerprint). That run had 249 findings, none of them
  high: 247 unused declarations and two `while` loops. The first baseline had
  408. The gate then fails on **new** critical or high findings only.
- **A pull request** is inspected in PR mode, what it changed; **a push to
  master** inspects everything, which Qodana Cloud keeps as the project's state.

**Run it locally**, the same way as CI, against a clean copy so the container
(which runs as root) writes into nothing of yours:

```sh
git ls-files -co --exclude-standard -z | tar --null -T - -cf - | tar -x -C /tmp/qd-src
docker run --rm -v /tmp/qd-src:/data/project -v /tmp/qd-results:/data/results \
  jetbrains/qodana-jvm-community:2026.1 --baseline tooling/config/qodana/baseline.sarif.json
```

About ten minutes on eight cores. The report is `/tmp/qd-results/qodana.sarif.json`
and the HTML under `report/`.

**Regenerating the baseline**, after a deliberate sweep of findings: run without
`--baseline`, then keep `$schema`, `version`, and of the one run `tool.driver`'s
`name`, `fullName` and `version`, `originalUriBaseIds` and `results`. That is
the shape the committed file has. What went into the first one is in the
commit that added it: 403 high findings on `qodana.starter`, most
of them `Constant values`, nullability data flow (overlapping NullAway), and
`AutoCloseable` used without `try` on the backend and windows, which live as
long as the application.

**Why the gate is new-issues-only.** A baseline of existing findings does not
have to be cleared before the tool is useful, and requiring that is how static
analysis gets switched off. An existing finding is something to schedule; a new
one arrived with a pull request and has somebody to ask about it.

**Expect overlap.** Error Prone, NullAway, PMD and ArchUnit already run on every
PR and block. Qodana is advisory precisely because most of what it reports will
be one of those findings again, or a style opinion this codebase has already
decided against. It earns its place on the few that are neither.
