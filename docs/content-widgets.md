# Goldberry — Content Widgets

Companion to `ARCHITECTURE.md`. Covers the optional content modules: HTML/markdown, PDF, charts, scientific plotting, code, terminal, vector/animation, media, and the parked web-engine module.

**The module pattern.** `goldberry-core` stays lean and license-flat (Apache-2.0 + permissive notices). Anything that brings a heavy native dependency or an attribution/copyleft obligation is quarantined in its own artifact with its own natives jars. Apps opt in per module; nothing here is a core dependency.

| Module              | Engine                  | Native size | License in                    | Status |
|---------------------|-------------------------|-------------|-------------------------------|--------|
| `goldberry-html`    | md4c (+ litehtml, open) | < 1 MB      | BSD-3-Clause, MIT             | **built**: `markdown-view` and `html-view`, neither through an engine |
| `goldberry-pdf`     | PDFium                  | tens of MB  | BSD-3 + bundled permissive    | planned (M4-adjacent) |
| `goldberry-charts`  | first-party (canvas)    | none        | Apache-2.0                    | **not an artifact** — merged into `:widgets` by ADR-0014 before this table was written, and the charts shipped there in M2. §3's argument about engines is untouched by where the widgets live |
| `goldberry-plot`    | first-party (on charts) | none        | Apache-2.0                    | post-v1 |
| `goldberry-code`    | Tree-sitter             | small       | MIT                           | candidate |
| `goldberry-terminal`| libvterm                | tiny        | MIT                           | candidate — strong for Scarlet |
| `goldberry-vector`  | ThorVG                  | small       | MIT                           | candidate — resolves SVG deferral |
| `goldberry-media`   | dav1d, libvpx, Opus, Vorbis, FLAC, minimp3, libyuv in one `libgoldberry-media` | ≤ 6 MB (3.7 on linux-x64) | BSD-2, BSD-3, CC0 | **built on FFmpeg, being moved off it** (2026-10-24, ADR-0651). Java demuxers and the reference decoders bound directly replace FFmpeg; the operating system's decoders stay behind the Decoder SPI. Royalty-free codecs built in, all I/O in Java. Design in `goldberry-media.md` and `ffmpeg-out.md`, which tracks the move |
| `goldberry-camera`  | SDL3 camera subsystem   | none new    | zlib (SDL3, already in core)  | planned |
| `goldberry-mic`     | SDL3 audio recording    | none new    | zlib (SDL3, already in core)  | planned |
| ~~`goldberry-web`~~ | webview/webview         | none new    | MIT                           | **not a module** — built as §9's `web-view` in `:widgets` (ADR-0441), a widget where the window system allows a child window (ADR-0442). Servo was the blocker and not the only route: `webview/webview` drives the desktop's own engine, so there is nothing heavy to quarantine. See §11 |
| `goldberry-gpu`     | SDL_GPU (in `libgoldberry`) | none new | zlib (SDL3, already in core)  | **built in part** (M4, `gpu-plan.md`): the GPU API, composited windows (the default, ADR-0480), GPU layers (ADR-0481) and `canvas3d` (ADR-0482). A widget module like the others here, though its engine is the GPU rather than a library |
| `goldberry-emoji`   | Noto Color Emoji        | font only   | SIL OFL 1.1                   | **built** (2026-09-17, ADR-0384) — the face reaches `:core` through an `EmojiFont` service and is routed into ordinary text by the itemizer (ADR-0393). **Noto's COLRv1 build** since 2026-09-23, drawn from its paint graphs (ADR-0456); it replaced OpenMoji, whose CC BY-SA asked for credit on screen |

---

## 1. `goldberry-html` — `html-view` and `markdown-view` (litehtml + md4c)

> **Built, and not as specified below.** *Both* halves landed without litehtml
> under them, and the second one is a decision rather than an accident
> ([ADR-0298](../book/src/adr/0298-html-is-a-document-and-not-an-engine.md)):
> `html-view` parses HTML in Java into a model of records and folds it into the
> same widgets `markdown-view` uses, which is what §1.1 below is superseded by.
> The engine is not deleted from the plan — it is the only way to get **real
> inline layout** and the text selection that follows from it — but nothing on
> screen is waiting on it any more. What §1.1 describes is therefore the
> architecture of a *future* renderer over the same model, not of what ships.
>
> The Markdown half landed first and
> without litehtml under it: md4c parses into a **model** — a sealed tree of
> records — and `markdown-view` renders that into `column`, `row` and `text`
> under the ordinary cascade, while `MarkdownHtml` writes the same tree out as an
> HTML fragment. §1.2 below assumed markdown would reach the screen *through*
> litehtml; it does not, and the reason is that litehtml is blocked on a wider
> native paint surface while a note's preview was not
> ([ADR-0295](../book/src/adr/0295-a-document-is-a-value-and-a-paragraph-is-a-row-of-words.md)).
>
> md4c is also **not** in a natives jar of its own: one MIT C file rides
> `libgoldberry`, and the parse crosses the FFM boundary once as an encoded event
> buffer rather than as thousands of upcalls
> ([ADR-0294](../book/src/adr/0294-a-parser-crosses-the-boundary-once.md)).
>
> §1.3's widget API is bind-shaped rather than `src=`-shaped: `markdown-view` takes
> §9's `bind=`, so an editor and its preview are two nodes over one property and a
> live preview needs no Java at all
> ([ADR-0296](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0296-a-preview-is-a-binding-not-a-callback.md)).
> `src=` is still not built, for the reason that record gives.
>
> §1.4's generated master stylesheet **is built**, and is a file rather than a
> generator: `html.css` and `markdown.css` are written in `var(--gb-*)`, so the
> cascade resolves them against whichever theme is on and there is nothing to
> regenerate on a theme switch. §1.5's supported list is the *engine's* and is
> not what ships; each view's own javadoc carries the honest one, and
> `docs/gaps.md` G17 has the summary.

**Scope.** Rendering *authored content*: documentation, help pages, changelogs, HTML email display, and markdown. Explicit non-goal: web browsing. The README promise is "renders your HTML content, beautifully and offline" — never "renders websites."

### 1.1 Architecture

litehtml is C++ with a virtual-class embedding interface (`document_container`), which FFM cannot implement directly. The container is therefore implemented **natively**, in C++, inside `libgoldberry-html`:

- Font callbacks (`create_font`, `text_width`, `draw_text`) route to the toolkit's HarfBuzz + Blend2D text stack — HTML renders in the embedded Inter/JetBrains Mono through the same shaping pipeline as every widget.
- Paint callbacks (`draw_background`, `draw_borders`, list markers) are direct Blend2D calls.
- Image decoding uses Blend2D's built-in codecs (PNG/JPEG/QOI); SVG images route to `goldberry-vector` when present (§7).

A thin **C API** faces Java: create/destroy document, set viewport + media parameters, layout at width, paint into a context with a clip, forward pointer events (for `:hover` and link hit-testing). Exactly **two upcalls** cross into Java:

1. `fetch(url, kind)` — images and linked stylesheets. All networking happens in Java (`HttpClient`), under the app's policy. The native layer never touches the network.
2. `anchorClicked(url)` — navigation is always an app decision.

The hot path (thousands of draw calls per page) never crosses the FFM boundary.

### 1.2 Markdown

`markdown-view` = **md4c** (tiny, MIT, CommonMark + tables/strikethrough/task-list extensions) parsing to HTML, rendered by the same litehtml pipeline with the theme master stylesheet. One extra dependency measured in kilobytes; markdown inherits theming, fonts, and golden-image testing for free. Code fences hand off to `goldberry-code` highlighting when that module is present, else render as plain `code` blocks.

> **A keystroke costs the paragraph, not the note**
> ([ADR-0389](../book/src/adr/0389-a-block-nobody-typed-in-keeps-its-widget.md)).
> Rebuilding the view with a new `Document` on every keystroke is what §1.3's
> binding does and what this widget's documentation tells an application to do, so
> the view matches each top-level block against the one that was in that place
> last build: a block whose source is unchanged keeps the widget it had, and the
> element tree stops at an identical description without walking under it
> ([ADR-0315](../book/src/adr/0315-a-rebuild-is-not-a-restyle.md)). Nothing to
> switch on, no previous document to hold, and no new API — a 50 kB note takes
> **2 ms of build for a keystroke, of which md4c is 1**, where it used to take 9.
>
> Two things this cannot see, and both do the safe thing. A block holding an
> image the application has not found yet is built again every frame until the
> picture arrives, so a late `ImageSource` still lands. And a view that **gains or
> loses** a handler rebuilds; a view that hands over a *different* handler object
> saying the same thing — `onLink(this::open)` written inside a build — does not,
> because a rendered link presses through the view rather than through the object
> it was built with.
>
> What this does **not** fix is a very large note: at 500 kB the style and layout
> passes still walk the whole document, because both are over every element by
> construction. Building only what is inside the `scroll` is what would fix that,
> and it is a decision of its own (`docs/gaps.md`).

### 1.3 Widget API

```kdl
scroll {
  html-view id="doc" src="help/getting-started.html"
}
scroll {
  markdown-view src="CHANGELOG.md"
}
```

> **What shipped is bind-shaped rather than `src=`-shaped**, for both views
> (ADR-0296, ADR-0298). `src=` is still not built, because reading a file from
> markup means deciding what a relative path is relative to and what a missing one
> does. An application reads the file and passes the text:
>
> ```kdl
> scroll { html-view bind="doc.source" link="doc.open" }
> ```

```java
var view = HtmlView.of(Path.of("help/getting-started.html"))
    .onLink(url -> app.navigate(url))
    .resources(new ClasspathResourceResolver("/help"));
```

`html-view` is a leaf render object; Yoga sizes it (measure = layout-at-width), the host `scroll` provides scrolling. Re-layout on width change; paints as a repaint-boundary layer.

### 1.4 Theming

litehtml requires the embedder to supply the **master stylesheet** (default styling of `h1`, `p`, `a`, `code`, `table`…). Goldberry generates it from the active theme: `--gb-*` colors, the typography scale, `--gb-selection`, link colors from `--gb-accent`. Regenerated on theme switch — HTML content is Nord-native in light and dark automatically. Media parameters fed honestly: logical viewport, device scale, and `prefers-color-scheme` mapped from the active theme.

### 1.5 Supported / not supported

Supported (current litehtml): HTML5 parsing; CSS selectors and matching with media queries; block/inline/table layout; **flexbox**; floats; positioned elements (relative/absolute); backgrounds incl. linear/radial gradients; borders and `border-radius`; lists; `:hover` and interactive pseudo-classes.

Not supported, by engine or by v1 decision:

- JavaScript, network, navigation — engine has none; app owns all three. (Feature, not gap.)
- CSS Grid, CSS animations/transitions, web components.
- Interactive form widgets (`<input>` etc.) — out of scope for a content renderer.
- ~~Text selection/copy — deferred to v1.x~~ **built**, and without an engine: a word reports where it
  was painted, an overlay paints the wash behind it, and `Paragraph.offsetAt` gives the character
  ([ADR-0301](../book/src/adr/0301-a-selection-is-geometry-the-frame-already-had.md)).

### 1.6 Testing & license

Deterministic by construction (embedded fonts, CPU raster) → golden-image tests of full documents in CI. litehtml BSD-3-Clause, md4c MIT; entries in `THIRD-PARTY-NOTICES`. Statically linked into `libgoldberry-html` via the CMake superbuild.

---

## 2. `goldberry-pdf` — the `pdf-view` widget (PDFium)

**Scope.** A real PDF viewer widget: continuous page view, zoom, selection, search, links, thumbnails. Chrome/Edge's rendering engine, so fidelity expectations are "what users already trust."

### 2.1 Architecture

PDFium exposes a **C API** (`fpdfview.h`, `fpdf_text.h`, …) — bound directly via jextract/FFM, no shim layer at all.

- **Rendering:** `FPDF_RenderPageBitmap` rasterizes into a caller-owned BGRA buffer → wrapped zero-copy as `BLImage` → composited as a repaint-boundary layer. Pages render at `zoom × window physical scale`, so text is re-rastered crisp on zoom rather than bitmap-scaled.
- **Threading:** PDFium is not thread-safe. All PDFium calls are serialized on **one dedicated PDF worker thread** per process; rendered `BLImage`s are handed to the UI thread. Page renders are therefore async by construction — the widget shows a placeholder fill until the raster lands.
- **Memory:** LRU cache of page rasters (budgeted in bytes, not pages); thumbnails are the same render call at small size, cached separately.

### 2.2 Widget features (v1)

- Virtualized continuous page list inside `scroll` (only visible ± prefetch pages are rendered).
- Zoom: fit-width / fit-page / percentage; re-render on settle, scaled preview during pinch/drag.
- Text selection from `FPDF_Text*` character quads, drawn with `--gb-selection`; copy to clipboard.
- Search with highlight quads; next/previous navigation.
- Link regions (`FPDFLink_*`) hit-tested through normal event dispatch — internal destinations scroll, external URLs raise `onLink`.
- Encrypted documents via a password callback.
- Document outline (bookmarks) exposed as a model the app can bind to a tree/list.

Deferred: form filling, annotation authoring, printing.

```kdl
pdf-view id="manual" src="manual.pdf" zoom="fit-width"
```

```java
var pdf = PdfView.open(Path.of("manual.pdf"))
    .onLink(app::openExternal);
pdf.search("flexbox");
```

### 2.3 Natives & license

PDFium's own build uses Google's gn/depot_tools — deliberately **not** vendored into the superbuild. The `:natives-pdf` module consumes the community **pdfium-binaries** prebuilts (pinned version, checksum-verified) and repackages them as `goldberry-pdf-natives-{platform}-{arch}` jars. License: BSD-3-Clause plus bundled permissive components (e.g. FreeType under FTL) — all listed in the module's `THIRD-PARTY-NOTICES`. The size cost (tens of MB) is the reason this module exists separately from core.

Rejected engines, for the record: **MuPDF** (best-in-class, but AGPL/commercial — unshippable inside an Apache-2.0 library) and **Poppler** (GPL — same problem).

---

## 3. `goldberry-charts` — first-party, and staying that way

**Decision: no third-party chart engine.** The survey is short and conclusive:

- Java chart libraries (JFreeChart, XChart, Orson) all render through Java2D/AWT — a heavyweight dependency Goldberry deliberately does not have, with weak GraalVM native-image support.
- ImPlot is the only serious native-side candidate, but it is welded to Dear ImGui's immediate-mode draw-list model — embedding it means hosting a second, philosophically opposite UI framework inside the render tree.
- GR framework has a real C API but brings its own device model and font rendering — charts would fight the theme and bypass the text stack.
- The genuinely great chart systems (ECharts, Vega, Observable Plot) are JavaScript and require exactly the browser engine core refuses to carry.

Charts aren't an *engine* problem the way PDF is: the importable surface is a few hundred lines of published algorithms, while the mismatch surface (fonts, theming, events, testing) is the entire library. So: build on the `canvas` primitive and inherit everything.

### 3.1 Borrow algorithms, not engines

- **Wilkinson's extended tick-labeling algorithm** for "nice" axis ticks.
- **LTTB downsampling** (Largest-Triangle-Three-Buckets) so a 100k-point series draws as a faithful ~1k-point polyline.
- **OKLCH color ramps** derived from the Nord aurora palette: categorical series colors from aurora + frost hues; sequential/diverging ramps interpolated in OKLCH (shared with the system-accent derivation utility).
- **`java.time`-driven time axes** (tick stepping across sec/min/hour/day/month/year boundaries).

### 3.2 Scope (guardrail)

`sparkline`, `line-chart`, `bar-chart`, `area-chart`, `donut-chart`; shared axis/legend/tooltip primitives; hover tooltips and crosshair via normal dispatch; enter/update animation via the ticker (reduced-motion aware). Data via a small `Series` model in Java, or inline KDL for small static data:

```kdl
bar-chart title="Releases" {
  series name="downloads" {
    point "0.1" 1200
    point "0.2" 3400
  }
}
```

**Deliberately not a plotting library.** Dashboard-grade, five widgets. Science-grade needs go to `goldberry-plot` (§4).

---

## 4. `goldberry-plot` — scientific plotting (first-party, post-v1)

Layered on `goldberry-charts` primitives (axes, legend, tooltip, ramps) — same substrate, bigger vocabulary. Still no third-party engine, for the same reasons as §3.

### 4.1 Scope

- **Plot types:** `scatter` (large-N), `histogram`, `box-plot`, `heatmap`, `contour`, `error-bar` decorations on line/scatter, step/stairs plots.
- **Scales:** log and symlog axes with correct log tick labeling (extension of the Wilkinson pass), shared/linked axes across plots (crosshair sync). **Dual y-axes are refused**, and this line used to ask for them: `charts.md` §3.4 argues that two measures at different scales are two charts, small multiples, or one indexed to a common base, and that a second y-scale is the most reliable way to make a chart say something untrue. The more specific document wins.
- **Large data:** spatial index (grid/quadtree) for hover/selection hit-testing on 10⁵–10⁶ point scatters; LTTB for series; density fallback (auto-switch scatter → heatmap above a point threshold).
- **Colormaps:** the perceptual scientific families (viridis/magma-class, public-domain colormap data) alongside Nord-derived ramps — science needs perceptual uniformity more than brand fidelity; both offered, viridis-class default for heatmaps.
- **Algorithms to implement:** Freedman–Diaconis binning for histograms, marching squares for contours, Welford/quantile passes for box plots.

### 4.2 Deferred / non-goals

Math-notation labels (LaTeX-style) — deferred; plain text + unicode only. 3D plotting — non-goal (that's a `canvas3d` application, not a plot widget). Maps/geo — non-goal. Interactive pan/zoom on plots is v1 of this module (it's table stakes for scientific use), implemented on normal pointer events.

### 4.3 Export

Because everything is Blend2D, `Plot.renderTo(image)` gives publication-quality PNG export at arbitrary DPI for free; SVG export deferred.

---

## 5. `goldberry-code` — syntax-highlighted code view (Tree-sitter)

**Why:** docs, changelogs, diff views, and any developer-facing app need highlighted code; and md4c code fences want a highlighter.

- **Engine: Tree-sitter** — C library, MIT, incremental parsing, the highlighting engine behind Neovim/Zed/GitHub. Grammars are themselves small generated C libraries; the module ships a curated set (Java, Kotlin, C, Rust, Python, JS/TS, JSON, KDL, CSS, HTML, Markdown, Bash) with an SPI to register more.
- **Widget:** `code-view` — read-only v1: highlighting via Tree-sitter queries mapped to theme token colors (a Nord highlight scheme ships in light and dark), line numbers, soft wrap toggle, selection + copy reusing the toolkit selection machinery.
- **Explicitly not v1:** editing. A code *editor* is text-editing depth (ARCHITECTURE §17) plus incremental re-highlighting — Tree-sitter's incrementality is designed for exactly that, so the seam exists, but the commitment doesn't.
- Native cost small; grammars statically linked into `libgoldberry-code`.

---

## 6. `goldberry-terminal` — terminal widget (libvterm)

**Why:** first-class for Scarlet Macaw OS (the system terminal app becomes a Goldberry widget) and broadly useful for dev tools.

- **Engine: libvterm** — tiny MIT C library implementing the terminal state machine (the one under Neovim's `:terminal`). It parses escape sequences and maintains the cell grid; Goldberry renders the grid.
- **Rendering fit is ideal:** a damage-rect-driven monospace cell grid in JetBrains Mono — the exact strengths of the existing text/raster pipeline. Truecolor maps through the theme (a Nord 16-color ANSI palette ships by default).
- **The real platform work is the PTY, not the terminal:** `forkpty`/`openpty` via FFM on Linux/macOS, **ConPTY** on Windows. This lands in the Backend SPI as an optional capability (`Optional<Pty> openPty(cmd, env, size)`) — the same pattern as `gpuSurface()`.
- v1: vt100/xterm-class emulation as provided by libvterm, scrollback buffer, selection + copy, clickable URLs (OSC 8 + heuristic). Deferred: sixel/kitty image protocols, ligatures.

---

## 7. `goldberry-vector` — SVG + Lottie (ThorVG)

**Why:** resolves two deferrals at once — SVG images in `html-view`/`image`, and animated vector illustrations (Lottie) for modern empty-states/onboarding polish.

- **Engine: ThorVG** — MIT, small, has a C API, renders SVG (a practical subset) and Lottie animations. CPU rendering into a buffer → `BLImage`, or its paints traversed to Blend2D.
- **Widgets:** `svg-view` (static, DPI-crisp re-raster on scale) and `lottie-view` (driven by the toolkit ticker; respects reduced-motion by rendering the final frame).
- Interaction with core: the `image` widget and litehtml's image callback route `image/svg+xml` here when the module is on the classpath; otherwise SVG is unsupported (as core documents).
- Note: Lucide icons do **not** move here — they remain precompiled paths in core with zero dependencies. This module is for arbitrary/user-supplied vector content.

---

## 8. `goldberry-media` — audio/video playback (reference decoders, bound directly)

> **In progress, and not on libVLC.** The engine this section used to name was
> replaced before any code was written
> ([ADR-0460](../book/src/adr/0460-media-is-ffmpeg-driven-from-java-not-libvlc.md)).
> The design is `goldberry-media.md` and the work is tracked in `media-plan.md`.
> What follows is the summary. Where the two disagree, the design wins.

- **Engine: the reference decoders and the operating system's, behind one Decoder SPI; everything else Java.** Since 2026-10-24 (ADR-0651, `ffmpeg-out.md`) the natives are dav1d, libvpx, Opus, Vorbis, FLAC, minimp3 and libyuv linked into one `libgoldberry-media` per target, bound directly; the demuxers (Matroska/WebM, MP4, Ogg, MP3), the threads, the queues, the clock and the state machine are Java, running under Goldberry's Clock SPI, which is what makes byte-exact golden tests of video possible. Before that the engine was FFmpeg driven from Java, and before that libVLC was the plan. libVLC lost on five counts, all recorded in the ADR: a pruned libVLC is 32–56 MB against ≤ 6 MB; its build is autotools plus about a hundred contribs and mingw-only on Windows; it bundles its own FreeType, HarfBuzz and gnutls; it owns its clocks; and `vmem` forces CPU frames.
- **Royalty-free codecs only.** VP8, VP9, AV1, Opus, Vorbis, FLAC, MP3 and PCM; Matroska/WebM, MP4, Ogg, FLAC, MP3 and WAV containers; SRT, WebVTT and ASS subtitles. H.264, HEVC, AAC and AC-3 are **not built**. An MP4 carrying them opens and reports `UNSUPPORTED_CODEC` naming the codec. The restriction is a default, not a ceiling: a **Decoder SPI** exists from v1, so an application that wants a patented codec brings a provider for it and answers for it itself.
- **All I/O in Java.** No native code reads a byte. Every byte arrives through a Java `MediaIO` (`FileIO`, `HttpIO` with ICY radio metadata) and a Java demuxer. The JDK therefore supplies HTTPS, proxies, authentication and HTTP/2, no TLS library is shipped on any platform, and the seek bar shows the ranges that are really buffered.
- **Bindings are this module's own.** The codecs are bound by hand in `goldberry-media` (`…media.ffm`) and not in `:natives`, and loaded from `libgoldberry-media` rather than from `libgoldberry`, so that an application which plays no media carries none of it. This is the second exception to §3.1's rule that no `MemorySegment` leaves `:natives`, and the reason is recorded ([ADR-0461](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/book/src/adr/0461-a-media-engine-binds-its-own-libraries.md)). The rule's other half still holds: no upstream type appears in the public API, and struct access is limited to one table checked against a probe compiled on every target.
- **Packaging.** One shared library per target in `goldberry-media`'s `natives-{platform}-{arch}` classifier jars, separate from its own jar (ADR-0495). Every upstream is BSD or CC0; each jar carries a `media-NOTICE.txt` naming them at the tags built. `-Dgoldberry.media.libdir` points at a directory for development.
- **Licence:** LGPL-2.1+ (never `--enable-gpl`, `--enable-nonfree` or `--enable-version3`), plus BSD-2 for dav1d. With no patent-pool codecs shipped, there is nothing per-app to review until an application adds a provider.
- **Widgets:** `video-view` (surface only), `media-controls`, `media-player` (the two combined, plus subtitles), and `audio-player` (compact controls, cover art, and the "now playing" line for internet radio). Music, podcasts and streams go through the same engine; audio-only playback is the engine with no video track. All four are built (phase 3): the picture is converted to BGRA as it is decoded, timed by the audio clock, and painted when it falls due ([ADR-0463](../book/src/adr/0463-video-is-converted-as-it-is-decoded-and-paced-by-the-picture.md)); the seek bar scrubs to keyframes while dragged and seeks exactly on release ([ADR-0464](../book/src/adr/0464-a-slider-says-when-a-gesture-ends.md)). Subtitles, cover art and "now playing" are later phases.
- **UI sound effects do not belong here.** Short, low-latency effect sounds (clicks, notification chimes) should not drag in an LGPL media stack. SDL3 — already inside `libgoldberry` — has a full audio subsystem: a small `Sound` API in core plays WAV effects through SDL audio, with a tiny public-domain decoder (stb-class) if OGG effects are wanted. Zero new dependencies; the earlier miniaudio idea is retired.

---

## 9. `goldberry-camera` — camera capture (SDL3)

**Zero new natives — of the *binary*, and not of the *surface*.** The module calls SDL3's camera subsystem directly (V4L2/PipeWire on Linux, Media Foundation on Windows, CoreMedia on macOS) and SDL3 is already statically linked in `libgoldberry`, so nothing new is compiled or shipped. What it still costs is the export list and the bindings over it: none of the SDL entries on that list today is a camera one, and `tray-icon` met this first and paid eleven symbols and two binding classes for it (ADR-0191). A separate artifact so that apps that don't use the camera never link camera code, and privacy review scopes to one small module.

- `camera-view` widget: device selection, live preview as a repaint-boundary layer updated at camera cadence (decoupled from the UI frame rate), format negotiation with YUY2/NV12 → BGRA conversion into `BLImage`, mirror option, `snapshot()` returning an image.
- **Permission states are widget states:** the OS prompt flow (SDL surfaces approval/denial events) renders as themed placeholders — `awaiting-permission`, `denied` with guidance — never a black rectangle. macOS app bundles need the camera usage-description plist key; documented in the module README.
- Testing: a synthetic color-bar/moving-pattern camera source ships for CI — capture UIs stay golden-image-testable with no hardware.
- Non-goals: encoding/recording-to-file (media territory), video-call transport (app domain). The frame-stream API is public precisely so apps can feed encoders or QR scanners themselves.

## 10. `goldberry-mic` — microphone capture & audio UI (SDL3)

**Zero new natives**, with §9's correction: SDL3's audio API supports recording devices and is already in the binary, so nothing new is compiled — and the symbols and their bindings are still to be written, because no audio entry is on the export list either.

- `AudioCapture`: device enumeration + PCM chunk stream (sample rate/format negotiated), delivered off-thread, exposed to Java as `MemorySegment`s with zero copies.
- Visualization widgets, canvas-based and theme-colored: `level-meter` (peak/RMS with proper decay ballistics), `waveform-view` (rolling buffer), `spectrum-view` (small first-party Java FFT — Vector API candidate).
- Same permission-state treatment as camera (microphone usage-description key on macOS).
- Testing: synthetic sources (sine, noise, sweep) for CI.

### 10.1 Audio mixer — three meanings, three answers

1. **In-app mixing** (multiple sounds at once, per-sound volume): already free — SDL3 mixes all audio streams bound to a device; the core `Sound` API and `AudioPlayer` expose per-stream gain. Nothing to build beyond the API surface.
2. **Mixer UI**: `knob` and the vertical `fader` slider variant live in core's control catalog; this module adds the meters, and a `channel-strip` composite (fader + knob + meter + mute/solo) ships as a gallery example rather than a widget — apps compose their own strips.
3. **System mixer** (other apps' volumes, output routing): out of toolkit scope — that's OS-specific session APIs, app territory.

---

## 11. Built elsewhere: `web-view` (webview/webview)

> **This is no longer a content module, and `goldberry-web` does not exist.** A
> web page ships as `web-view` in `:widgets`, beside `tray-icon` in §9's
> `widget.shell` group
> ([ADR-0441](../book/src/adr/0441-a-web-page-is-a-window-not-a-box.md)), and it
> is a widget wherever the window system allows a child window
> ([ADR-0442](../book/src/adr/0442-a-page-is-a-child-window-where-the-window-system-allows-one.md)).
> What follows is why the module was dissolved rather than built, and where a
> page can be a box.

**The parked entry was right about Servo and wrong that Servo was the question.**
libservo is Rust-only against a deliberately unstable API, so the module would
have owned a `cdylib` shim and its breakage — all true, and it is why nothing was
built for two milestones. What nobody checked is whether a page needed an engine
of *this project's* at all.

[`webview/webview`](https://github.com/webview/webview) is MIT, is one header,
and **brings no engine**: it drives WebKitGTK, WebView2 or WKWebView, which the
desktop already has. So neither of the two conditions that quarantine a module
here applies — there is no heavy native payload and no attribution or copyleft
obligation. Nothing is vendored and nothing is shipped.

**What it cannot do is rasterize into a buffer**, which is the third rule §11.1
of `ARCHITECTURE.md` states for everything in this document. There is no
offscreen surface: a page is always a real platform window. And a Wayland session
allows neither reparenting a foreign surface into another client's window nor
placing a window where a widget is — so a `web-view` that was a box in a layout
would be a box on X11, Windows and macOS and a loose window on the default Linux
desktop.

ADR-0441 concluded from this that a page is **a window the application opens**,
not a widget, and that half of the section was overtaken the next day. The
objection was to a *silent* fallback, not to embedding
([ADR-0442](../book/src/adr/0442-a-page-is-a-child-window-where-the-window-system-allows-one.md)),
so `WebView` **is** a widget: it has a box, takes part in layout, and the page's
own platform window is made a child of the application's, placed over that box
and moved with it.

| Session | What a `web-view` does |
|---|---|
| X11 | the page is reparented into the toolkit's window and is never the window manager's ([ADR-0446](../book/src/adr/0446-an-embedded-page-is-never-the-window-managers.md)); the window stays on the GPU ([ADR-0491](../book/src/adr/0491-a-page-under-x11-keeps-its-window-on-the-gpu.md)) |
| macOS | the page is a subview of the window's content view ([ADR-0458](../book/src/adr/0458-a-page-on-macos-is-a-view-not-a-window.md)) |
| Windows | `SetParent`, written and not yet verified on a machine |
| Wayland | **opens nothing and paints why**: the protocol allows neither reparenting a foreign surface nor placing a window where a widget is |

A page parks itself while a modal is up
([ADR-0444](../book/src/adr/0444-a-page-stands-aside-for-a-modal.md)), because
a child window is drawn above everything the toolkit paints. `WebViews.open`
stays as the separate-window form — a handle that navigates, evaluates and
closes — which is `tray-icon`'s shape and why both live in `widget.shell`.

**The native library is separate and optional.** `libgoldberry-webview` is built
only where WebKit's development headers are present, is linked into nothing, and
is opened on demand — because linking WebKitGTK into `libgoldberry` would make
GTK and WebKit load-time dependencies of *every* Goldberry application on Linux.
Where it is absent, `Capability.WEB_VIEW` is not reported and `WebViews.open`
answers empty.

**CEF-OSR remains the documented escape hatch** for an application that needs
Chromium specifically, and it is the one engine that *would* have made a real
`web-view` box possible, because it renders into a buffer. It is also a
hundred-megabyte vendored binary per platform, which is this document's
quarantine case in its purest form — the same licence-and-provenance question
`goldberry-pdf` is parked on. An application that needs it embeds it itself.

---

## 12. License summary (modules)

| Module    | Engine license           | Downstream obligation for apps |
|-----------|--------------------------|--------------------------------|
| html      | BSD-3 (litehtml), MIT (md4c) | notice file only |
| pdf       | BSD-3 + FTL etc.         | notice file only |
| charts    | Apache-2.0 (ours)        | none beyond core |
| plot      | Apache-2.0 (ours)        | none beyond core (colormap data public-domain) |
| code      | MIT (Tree-sitter + grammars) | notice file only |
| terminal  | MIT (libvterm)           | notice file only |
| vector    | MIT (ThorVG)             | notice file only |
| media     | BSD-2 (dav1d), BSD-3 (libvpx, Opus, libogg, libvorbis, FLAC, libyuv), CC0 (minimp3) | The notices travel in `licenses/` and in each natives jar's `media-NOTICE.txt`. No patent-pool codec is shipped, so a codec/patent review falls only on an app that adds a DecoderProvider for one |
| camera    | zlib (SDL3, already shipped) | none new; OS permission prompt + macOS usage-description key |
| mic       | zlib (SDL3, already shipped) | none new; OS permission prompt + macOS usage-description key |
| ~~web~~   | MIT (webview/webview)    | **not a module** — `web-view` ships in `:widgets` (ADR-0441). Notice file only, and nothing is vendored: the engine is the desktop's own WebKitGTK, WebView2 or WKWebView, under whatever licence the user's OS ships it |
| emoji     | CC BY-SA 4.0             | **visible attribution required** (about box / credits) |
