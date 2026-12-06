# litehtml rendering probe

This opt-in experiment runs a real litehtml document through a test
`document_container` and replays its drawing callbacks with Goldberry's
rasterizer. The fixture obtains its stylesheet, image and font measurements
from the host. The Java test checks text, the image, a solid border, a linear
gradient and nested rounded clipping. [litehtml v0.10 container API](https://github.com/litehtml/litehtml/blob/v0.10/include/litehtml/document_container.h)

## Run on Linux

Set `JAVA_HOME` to JDK 25. From the repository root, build the private probe
with CMake 3.24 or newer and a C++ compiler. CMake verifies the pinned
upstream archive when it downloads the source. [litehtml v0.10 release](https://github.com/litehtml/litehtml/releases/tag/v0.10)

```bash
cmake -S tooling/tools/litehtml-probe -B build/litehtml-probe
cmake --build build/litehtml-probe --parallel 3

./gradlew :optional:html:test --tests '*LitehtmlProbeTest' \
  -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/absolute/path/to/libgoldberry.so \
  -Dgoldberry.native.required=true \
  -Dgoldberry.litehtml.probe.library="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so"
```

For an offline build, pass `-DFETCHCONTENT_SOURCE_DIR_LITEHTML=/path/to/litehtml-0.10`
when configuring CMake. Use an unpacked copy of the verified upstream archive.
The verification value is in `CMakeLists.txt`. Upstream source and its notices
stay in the build cache. [litehtml licence](https://github.com/litehtml/litehtml/blob/v0.10/LICENSE) ·
[Gumbo sources and notices](https://github.com/litehtml/litehtml/tree/v0.10/src/gumbo)

The normal HTML test suite skips the probe when the library property is
absent. The native bridge exists only in this CMake target. The test owns the
FFM callback and replay resources for the duration of a fixture run.

## Compare drawing transports

The comparison uses an offline operations report at 800×840, then resizes the
same parsed document to 480×960. Both modes use the same font queries, resource
lookups and Goldberry replay. One mode calls Java for each paint command. The
other delivers a length-framed paint batch once per frame.

```bash
./gradlew :optional:html:benchmark --tests '*LitehtmlBatchBenchmark' \
  --max-workers=1 -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/absolute/path/to/libgoldberry.so \
  -Dgoldberry.native.required=true \
  -Dgoldberry.litehtml.probe.library="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so"
```

The benchmark warms both paths and alternates their order. It reports first
render and retained resize separately, with phase times, native-to-Java paint
deliveries and allocated Java heap bytes on the benchmark thread. Timing
ends before the pixel readback. The HTML test suite compares the full frames.
[Measured results](../../../docs/verification.md#engine-backed-html-probe)

## Profile text width lookups

Compare fresh document layout and retained resize across the operations
report, a mixed-language article and an invoice. Both paths use batched
painting. The article changes its heading size at the narrower viewport.
The memo stores exact text and font sizes for the fixture's single
bundled face. Each document owns its memo through resize. It keeps up to
4,096 entries and 512 KiB of UTF-8 key text. Other widths still query the host
after either budget fills.

```bash
./gradlew :optional:html:benchmark --tests '*LitehtmlWidthBenchmark' \
  --max-workers=1 -Pgoldberry.skipNative=true \
  -Dgoldberry.native.library=/absolute/path/to/libgoldberry.so \
  -Dgoldberry.native.required=true \
  -Dgoldberry.litehtml.probe.library="$PWD/build/litehtml-probe/libgoldberry_litehtml_probe.so"
```

Read the width attempts, memo hits and synchronous width requests alongside
the layout times. Retained key bytes measure the text stored in the memo.
The Java allocation figures describe the benchmark thread. [Measured results](../../../docs/verification.md#text-width-profile)

## Check links after resize

Use the Linux test invocation above with `--tests '*LitehtmlInteractionProbeTest'`.
It loads the offline incident handoff fixture at a wide viewport and resizes
the same parsed document to a narrow viewport. The probe emits semantic nodes
in document order and separate rectangles for the visible fragments of each
inline link. The test compares those rectangles with the painted link ink.

The test also sends points to litehtml's own hit testing and records the
activation destination in the host. It checks the wrapped fragments, the gap
between them and a point from the previous layout. The snapshot models a
named landmark, headings and links, including an explicit label and a text
fallback. The fixture keeps its destinations offline.

## Check keyboard focus and the semantics tree

Use the Linux test invocation above with `--tests '*LitehtmlKeyboardProbeTest'`.
It projects the two retained-layout snapshots into one Goldberry offscreen
session. The test visits links with Tab and Shift+Tab, activates them with
Enter, and verifies that replacing the layout keeps focus on the same link.
Each link contributes a single focus target, including the link with two
painted fragments.

The probe projects main, navigation and named section landmarks as `GROUP`,
headings as `TEXT`, and links as `BUTTON`. The retained view also handles
pages without landmarks or semantic nodes. Use `--tests '*RetainedProbeTest'`
for the native identity checks and `--tests '*DocumentViewTest'` for the
widget projection. IDs remain stable when layout hides earlier nodes, even
when authors omit or reuse HTML IDs. The native interaction test checks
pointer hits against individual fragments.

## Rehearse the platform classifier

Configure the CMake probe first and set `JAVA_HOME` to JDK 25. Supply a
module path with the built Goldberry Common, Natives, Core, Widgets and HTML
Java jars, plus SLF4J and JSpecify. Pass the matching core renderer separately.

```bash
bash tooling/tools/litehtml-probe/rehearse.sh \
  /path/to/goldberry-module-dir /absolute/path/to/core-renderer
```

Run on the target with a matching compiler and JDK. The script selects the
Goldberry classifier for Linux x64, Linux AArch64, macOS AArch64 or Windows
x64. On Windows, use Git Bash and pass a Windows-style module path with `;`
between entries. Set `GOLDBERRY_LITEHTML_PROBE_BUILD` if CMake was configured
outside `build/litehtml-probe`. The Linux x64 script remains an entry point
for the original invocation.

Each run writes a resource-only classifier and a named consumer to a new
`classifier.*` directory inside the CMake build. The consumer loads the
adapter from the classpath classifier and exercises its font callbacks. A
fresh launch with an empty classpath checks that ordinary HTML still works
and the adapter reports the target-specific dependency. The jar includes
both upstream licence texts. [Classifier evidence](../../../docs/verification.md#platform-classifier-rehearsal)

## Open the retained document view

Use the same module path and renderer as in the classifier rehearsal.

```bash
bash tooling/tools/litehtml-probe/rehearse.sh \
  /path/to/goldberry-module-dir /absolute/path/to/core-renderer --view
```

The view opens the offline incident handoff fixture. Resize the window to
change the pane and reflow the same litehtml document. The mounted widget
measures its own viewport and keeps the native document on one virtual
worker. The worker opens, lays out and closes the document. The UI receives
the raster, semantic nodes and link fragments together for the current
request. Tab reaches each projected link with a focus region. Enter gives its
destination to the application, which puts it in the window title.

Once the pane presents a raster, it owns primary click events. The worker
asks litehtml's hit test which element is on top at the click. Rounded
overflow uses the same fitted outline as paint. The owner's border outline
governs its own hit surface and its content outline clips its descendants.
Clipped rendering items are excluded for the duration of the search.
The UI delivers the original link destination when that frame is still
current. An `aria-hidden` link can receive pointer activation while staying
out of the semantics tree and Tab order.

For a bounded run on SDL's dummy driver, add `--check-resize` after `--view`
and set `JAVA_TOOL_OPTIONS=-Dgoldberry.backend.videoDriver=dummy`. The check
changes the pane from 640×300 to 320×400 in a fixed 800×480 window. It checks
that the playbook link is focusable with one fragment in the wide pane and
two in the narrow pane.

Use the Linux test invocation above with `--tests '*HtmlLayoutViewTest'` to
exercise coalesced pane resizes, focus retention, document replacement and
owner-thread teardown. The offscreen tests hold UI deliveries to check that
superseded layouts and completions after unmount stay out of the widget tree.
Use `--tests '*LitehtmlPointerProbeTest'` for rectangular and rounded
overflow, nested and padded clips, stacking, and pointer activation of an
`aria-hidden` link. Focus outlines use rectangular fragment bounds.

This command rehearses the internal pane with the probe library. Applications
use `HtmlLayoutView` from `goldberry-html` and the matching production
classifier. The production library has a separate ABI check and excludes
the benchmark entry points.
[Engine-backed HTML](../../../docs/snapshot/components/content.md#engine-backed-html)

## Use prepared images

Give `HtmlLayoutView` an `ImageSource` backed by preloaded Goldberry images.

```java
var images = Map.of("badge.png", badge);
var pane = HtmlLayoutView.of(html).images(images::get);
```

Lookups receive the original parsed names on the layout worker. The worker
holds the image and its intrinsic pixel dimensions for the document's
lifetime. A missing name is memoized as well. Use a new resolver to load a
different set of prepared images. Supply stable pixel storage that the worker
can read.

A missing `img` renders its alt as text. A missing CSS image leaves the
other background paint visible. Resolved non-repeating CSS images use the
engine's background size, position and clipping. The pane delegates every
name to the application and performs no resource fetching.

Use `--tests '*LitehtmlImageProbeTest'` with the Linux test invocation to
exercise prepared images, missing names and resolver replacement.

## Retained probe limits

| Input or output | Limit |
| --- | --- |
| Prepared HTML or CSS | 1,048,576 UTF-16 code units per string. NUL is invalid. |
| Viewport raster | Positive width and height with up to 4,194,304 pixels. |
| Semantic snapshot | Up to 4,096 nodes and 4,096 link regions per frame. |
| Paint delivery | Up to 4,096 bytes per callback row and 8 MiB per paint batch. |
| Pointer reply | Up to 4,096 bytes. |

The probe measures and paints with one bundled face. The offline fixtures use
`fixture.css` and a checker named `fixture-image`. A mounted pane supplies
its own image resolver. The paint bridge handles solid fills, uniform solid
borders, linear gradients, non-repeating images and nested rounded clips.
Radial and conic gradients, dashed and nonuniform borders, repeated
background images, list markers and text transforms fall outside this probe.

Use `--tests '*RetainedProbeLimitsTest'` with the Linux test invocation to
exercise prepared inputs and the raster budget. Its radial-gradient and
dashed-border cases check that a failed layout preserves the previously
completed raster and ends that retained document.

## Run the classifier consumer as a native executable

Use the directory printed by the classifier rehearsal as `classifier_run`.
Point `GRAALVM_HOME` at a JDK 25 GraalVM with Native Image, and use the same
Java module path as in the JVM rehearsal. The metadata here covers Linux x64
and includes the native resource, the call descriptors and the font callback
used by the consumer.
[Native Image FFM configuration](https://www.graalvm.org/jdk25/reference-manual/native-image/native-code-interoperability/ffm-api/)

```bash
image_dir="$PWD/build/litehtml-probe/native-image"
mkdir -p "$image_dir/tmp"
TMPDIR="$image_dir/tmp" "$GRAALVM_HOME/bin/native-image" --parallelism=2 -J-Xmx4g \
  -J-Djava.io.tmpdir="$image_dir/tmp" \
  --module-path "$classifier_run/litehtml-classifier-consumer.jar:$modules" \
  --class-path "$classifier_run/goldberry-html-probe-0-local-natives-linux-x64.jar" \
  --enable-native-access=dev.goldberry.rehearsal.litehtml,dev.goldberry.natives \
  -H:+UnlockExperimentalVMOptions \
  -H:ConfigurationFileDirectories="$PWD/tooling/tools/litehtml-probe/native-image/classifier" \
  -H:-UnlockExperimentalVMOptions \
  -o "$image_dir/litehtml-classifier-smoke" \
  --module dev.goldberry.rehearsal.litehtml/dev.goldberry.rehearsal.litehtml.ClassifierProbe

"$image_dir/litehtml-classifier-smoke" \
  -Dgoldberry.native.library=/absolute/path/to/libgoldberry.so
```

For the retained view, use the jars produced by the `--view` run.
Select `tooling/tools/litehtml-probe/native-image/view` for
`ConfigurationFileDirectories` and
`dev.goldberry.rehearsal.litehtml/dev.goldberry.rehearsal.litehtml.RetainedViewApp`
for `--module`. Grant native access to `dev.goldberry.html` and add
`--add-exports=dev.goldberry.html/dev.goldberry.html.litehtml=dev.goldberry.rehearsal.litehtml`
for this internal probe. Give `-o` a separate executable path. The output
embeds the classifier and the offline fixture. Run its bounded resize check
with the installed core renderer.

```bash
"$image_dir/litehtml-retained-view" \
  -Dgoldberry.native.library=/absolute/path/to/libgoldberry.so \
  -Dgoldberry.backend.videoDriver=dummy --check-resize
```
