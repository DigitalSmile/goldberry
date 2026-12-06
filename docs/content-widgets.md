# Content widgets and optional modules

Goldberry's core provides layout, text and rendering. Applications add optional
modules for content features. Media and Vector supply native libraries through
their own platform classifiers. Capture and GPU use SDL in the core native
library. [Module layout](ARCHITECTURE.md), [Installation](../book/src/getting-started/installing.md)

For proposed additions, start with the [content module implementation plan](content-modules-plan.md).

## 1. HTML and Markdown

`goldberry-html` provides `html-view` and `markdown-view`. HTML and md4c's
Markdown output feed Goldberry's document model, shaped text, image loading
and stylesheet scopes. HTML author styles are scoped to the document and
follow the chosen adaptation mode. The same module contains the HTML and
Markdown conversions for marked text.
[Content guide](../book/src/components/content.md), [Rich input](../book/src/components/forms.md#markdown-and-html)

## 2. PDF

The planned `goldberry-pdf` module will interpret a documented PDF subset in
Java and draw pages with Goldberry's existing rasterizer. The first target
is a first-page attachment thumbnail. The proposed `pdf-view` adds virtualized
pages, zoom, links, search and text selection. Workers will render visible
pages or tiles and cache them by byte size. [PDF engine plan](pdf-engine-plan.md) ·
[Engine decision](snapshot/adr/0765-pdf-pages-are-interpreted-in-java.md)

## 3. Charts

`line-chart`, `area-chart`, `bar-chart`, `donut-chart` and `sparkline` ship
in `goldberry-widgets`. They share the toolkit's canvas, text, theme and input
handling. `statistic` can display a sparkline. Applications own the data and
refresh policy.
[Chart design](charts.md), [Chart guide](../book/src/components/charts.md)

`chart-dashboard` composes these and other application-supplied widgets into
ordered cards with optional add, edit and remove actions.
[Dashboard guide draft](snapshot/charts.md#chart-dashboard)

The snapshot also includes waterfall, bullet, state timeline and Gantt
charts. Each can be used on its own or in the dashboard.
[Chart guide draft](snapshot/charts.md#waterfall-chart)

## 4. Scientific plotting

The optional `goldberry-plot` artifact uses the chart scales and ticks from
`goldberry-widgets` and the toolkit's canvas. Its five plot types cover
paired measurements, frequencies, scalar grids, equal-value contours and
sample summaries. Each supports pointer and keyboard inspection, panning
and zooming.
[Scientific plots guide draft](snapshot/plots.md) ·
[Verification](verification.md#scientific-plot-types-and-viewport)

Spatial indexing for large datasets remains open work.
[Worklist](TODO.md#content-modules)

## 5. Code view

A code view remains a candidate for a separate artifact. The proposed initial
scope is read-only text with syntax highlighting, line numbers, wrapping,
selection and copy. Tree-sitter is the candidate parser. [Open work](TODO.md#content-modules)

## 6. Terminal

A terminal remains a candidate for a separate artifact. The proposed libvterm
surface would render the cell grid in Goldberry and use an OS PTY on Linux
and macOS or ConPTY on Windows. The proposed first scope includes scrollback,
selection, copy and clickable links. [Open work](TODO.md#content-modules)

## 7. SVG and Lottie

`goldberry-vector` uses ThorVG to draw `svg-view` and provides an SVG image
decoder to the toolkit. Its four platform classifiers carry the native
library and notices. Lottie animations use the Java renderer through
`AnimationView`. Lucide icons are precompiled path data.
[Drawing guide](../book/src/components/drawing.md)

## 8. Media

`goldberry-media` provides `audio-player`, `video-view`, `media-controls`
and `media-player`. Java owns I/O, demuxing, clocks and queues. Bundled
royalty-free reference codecs, operating-system decoders and application
providers share a Decoder SPI. Native classifiers carry the codecs' notices.
[Media internals](goldberry-media.md), [Media guide](../book/src/components/media.md)

## 9. Camera

`goldberry-camera` provides device discovery, capture and `camera-view`.
SDL captures from platform devices and reports permission and disconnect
events. The module supplies a synthetic source for tests. The macOS usage
description belongs in the application bundle.
[Camera guide](../book/src/components/camera.md)

## 10. Microphone

`goldberry-mic` provides SDL recordings as a sample source, with
`level-meter`, `waveform-view` and `spectrum-view` widgets. The module
includes a synthetic signal for test and demonstration use.
[Microphone guide](../book/src/components/microphone.md)

## 11. Embedded web view

`web-view` ships in `goldberry-widgets`. It embeds the platform's web engine
where the desktop supports a child window. See the guide for engine
availability, composition limits and access to page scripts and cookies.
[Web view guide](../book/src/components/content.md#the-web-view)

## 12. Licences

The shipped dependency list and attribution terms are maintained in
[third-party notices](../THIRD-PARTY-NOTICES.md). Published native classifier
jars also carry notices for their bundled libraries.
