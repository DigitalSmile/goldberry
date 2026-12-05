# AWT-free PDF engine implementation plan

Build a read-only PDF engine in Java 25 as `:optional:pdf`, published as
`dev.goldberry:goldberry-pdf` with JPMS name `dev.goldberry.pdf`. The first
deliverable is a first-page thumbnail for a Tessera attachment. A whiteboard
can use the same page API to request a larger image. The interactive
`pdf-view` comes after the engine can paint and identify its supported input.
All module and API names on this page are proposed. [Engine decision](snapshot/adr/0765-pdf-pages-are-interpreted-in-java.md)

## What the first version reads

Use the PDF 1.7 specification as the reference. Publish a feature matrix with
the fixtures that demonstrate each row. A PDF version number alone tells the
viewer little about the features on a page. [ISO 32000-1](https://pdfa.org/resource/iso-32000-1/)

| Area | First thumbnail | First interactive viewer |
|---|---|---|
| Document structure | Unencrypted file, classic cross-reference table, indirect objects, page tree and inherited resources, media and crop boxes, page rotation | Add cross-reference streams, compressed objects, hybrid references and incremental revisions. Resolve the newest live entry, including free entries. |
| Painting | Graphics-state stack, affine transforms, solid DeviceGray/DeviceRGB fills and strokes, paths, fill rules and rectangular clips | Add nested Form XObjects with local resources, arbitrary path clipping and the stroke styles exercised by the corpus. |
| Images | An 8-bit RGB or grayscale image XObject with Flate compression and no predictor | Add common Flate predictors and ordinary grayscale/RGB JPEG scans through Goldberry's existing JPEG decode path. |
| Text | The first image-only fixture needs no font support. Text on a page returns an unsupported-feature result until glyph painting lands. | Start with embedded TrueType, including subset Type 0 fonts using Identity-H and CIDFontType2. Paint the specified glyphs and advances. Use ToUnicode mappings for search and copy. |
| Interaction | Page count, page dimensions and a requested-size thumbnail | Visible pages, zoom, links, search, selection and copy wherever the document supplies usable text. A scan without a text layer stays image-only. |

Defer encryption, forms, scripts, OCR, signing, editing, CFF/Type 3 fonts,
complex transparency and JBIG2/JPEG 2000 decoding. Report an unsupported
document at open time or an unsupported visible feature at page render time,
including the page and feature where known. Keep other supported pages
usable. Missing Unicode mapping can disable extraction for a run while its
glyphs still paint. Never return a successful blank thumbnail for omitted
visible content.

## Implementation sequence

1. **Establish the module and its boundary.** Follow the existing optional
   module layout and publication registry. Keep file access, PDF syntax,
   graphics interpretation and view state in separate packages in the one
   module. An application opens a closeable document from a path or owned
   byte snapshot. The document owns its backing storage and releases it on
   close. Expose page dimensions, bounded raster requests and typed failures.
   Keep parser objects, native handles and scratch buffers private. Use
   `jdeps --print-module-deps` on a minimal modular consumer and run it
   in a `jlink` image that omits `java.desktop`. Inspect the distribution
   for PDFium binaries as part of the same packaging check.
   [Module map](ARCHITECTURE.md#optional-modules)
2. **Deliver one thumbnail end to end.** Start with a self-authored one-page
   PDF containing a coloured path and an asymmetric Flate image. Follow
   `startxref` through the trailer and page tree, resolve stream lengths, then
   interpret the page into an immutable list of drawing operations in page
   coordinates. Replay it into a worker-owned offscreen surface using the
   existing Goldberry CPU rasterizer. Probe the exported paint operations
   first, including clipping and pixel ownership. Add a narrow toolkit
   primitive only for a demonstrated gap. Pass a completed Goldberry image
   to the UI. **Pass when** a renderer-free test reads the page box and a
   renderer-backed test checks its four corners after cropping, rotation and
   rendering at two sizes. Opening an encrypted file returns a typed result.
3. **Cover representative attachments.** Add a born-digital report with
   embedded subset fonts and Cyrillic text, a scanned page, and a slide with a
   reused Form XObject. Implement the viewer column of the matrix fixture by
   fixture. Resolve character codes to glyph IDs separately from Unicode
   extraction. Apply the font/text matrices, widths, spacing and `TJ`
   adjustments when positioning glyphs. Store Unicode spans with page-space
   quadrilaterals. Use one crop/rotation transform for pixels, text and link
   rectangles. **Pass when** a rotated phrase can be selected at two zooms
   and copied verbatim, a JPEG scan paints, and a link lands on the correct
   page after an incremental update.
4. **Build the viewer.** Bind an application-owned document to an immutable
   `pdf-view`. Its element or `State` owns the viewport, focus, selection and
   subscriptions. Render visible pages or tiles on bounded workers. Key the
   byte-budgeted cache by document revision, page, scale, rotation and tile.
   Cancel obsolete requests on zoom, replacement or unmount. Discard stale
   completions and release their surfaces before they reach the UI. Send URI
   activations to the application and resolve in-document destinations in the
   view. Add find next/previous, keyboard page navigation, zoom, copy and
   named page/link semantics. **Pass when** switching files during rendering
   displays only the new document and an evicted page can be revisited.
5. **Verify and ship the opt-in.** Register the markup widget and wire a
   Showcase attachment preview. Stage the guide heading, catalogue row and
   paired Java/KDL examples with the supported-feature matrix. Exercise KDL
   discovery in a consuming application on the module path. Run a GraalVM
   native-image smoke test on each supported desktop target that actually
   opens a fixture, renders a thumbnail and extracts a phrase. Compare a base
   app with the same app plus PDF to measure the additional packaged bytes.
   The artifact needs only Goldberry's normal platform runtime.
   [Release staging](snapshot/README.md) · [Testing](testing.md)

## Resource limits and verification

Treat document bytes as untrusted. Set explicit budgets for input size,
resolved objects, recursion, decoded stream bytes, image and tile pixels,
and in-flight work. Check dimensions and offsets before allocation, bound
inflation while reading, and detect reference cycles. Document close cancels
outstanding work and releases backing storage once its readers have stopped.
The engine resolves embedded resources locally. The host decides whether to
open an external link.

Keep the small fixtures deterministic and record redistribution rights for
any third-party sample. Assert object resolution, glyph placement, extracted
text and error results in Java-only tests. Cover truncated streams, invalid
offsets, cycles, budget exhaustion and an unsupported page beside a supported
one. Use renderer-backed pixel goldens with known expected output, and a
driven event loop for zoom, selection, cancellation and close. Benchmark
first-thumbnail latency, repeated zoom, peak memory and raster-cache bytes
on the same fixtures. Keep timing measurements in the benchmark lane.
