# Document views and UI sound

## First implementation

1. Let `html-view` and `markdown-view` resolve `src=` through the application's
   `Named` registry. A registered `DocumentSource` supplies prepared text at
   inflation. Preserve the existing `bind=` override and test literal fallback,
   unknown names and invalid markup. Keep I/O in application code.
2. Expose a code highlighting provider for named Markdown fences and HTML
   code blocks. Apply CSS colors to ranges of existing text. Verify the
   provider path and plain fallback, including selection and copy offsets.
3. Add a core API for preloaded, short PCM effects. Reuse SDL audio on a
   bounded worker. Test ownership, queue limits and device failure. Verify
   playback with SDL's dummy driver before testing with a physical device.

## Rendering follow-ups

- **Large Markdown previews.** Start with a heading navigator and one mounted
  section. On the local JDK 25 benchmark, the 500 kB note averaged 190 ms for
  styling and 67 ms for layout, compared with 19 ms for parsing measured
  separately. With parsing excluded from both measurements, the sectioned
  preview mounted 60 elements on the first frame and the full view mounted
  43,674. The continuous viewport uses a measured window and keeps the full
  document text order for selection. It supports Tab traversal to distant
  links and tasks. Revisit incremental parsing if measurements of a live
  preview show parsing becoming a bottleneck.
  [Benchmark and renderer checks](status.md#continuous-markdown-viewport) ·
  [Viewport decision](snapshot/adr/0778-continuous-markdown-mounts-a-window-of-blocks.md)
- **Engine-backed HTML.** The standalone litehtml v0.10 probe paints an
  offline fixture through Goldberry. It measures and draws text with the
  bundled font, resolves the stylesheet and image in the host, and replays
  a border, a three-stop gradient and two nested rounded clips. The report
  benchmark verified exact pixel parity with batched paint and mixed
  first-render timing. A document-local width memo reduced font lookups and
  frame times on three fixtures, including an article that changes heading
  size on resize. The interaction probe confirmed that link regions and
  semantic order follow the retained document through a resize. The keyboard
  probe projects that snapshot into the toolkit's semantics tree, and a
  named consumer loads the Linux x64 classifier. The private application
  rehearsal mounts a measured pane in a fixed-size window for its resize
  check. The mounted widget owns the layout worker and delivers the pixels,
  semantics and link fragments together on the UI thread. The pane sends
  primary clicks to litehtml's hit test on the worker. Rectangular and rounded
  overflow clips and stacking order determine the winning target. The UI
  delivers the original destination while the frame is current, including
  pointer activation for `aria-hidden` anchors. The pane supports nested
  landmarks and links without author IDs. The private view resolves prepared
  images and exercises missing-resource fallbacks. The public Java view and
  its opt-in classifier carry this contract forward in the working tree.
  The hosted Snapshot built the adapter and verified the packaged classifier
  on Linux x64 and AArch64, macOS AArch64 and Windows x64.
  [Hosted classifier checks](https://github.com/DigitalSmile/goldberry/actions/runs/47634303863) ·
  [Batch benchmark](status.md#batch-benchmark) ·
  [Text width profile](status.md#text-width-profile) ·
  [Link and semantics check](status.md#links-and-semantics-after-resize) ·
  [Keyboard and classifier rehearsal](status.md#keyboard-focus-projection) ·
  [Mounted document pane](status.md#mounted-document-pane) ·
  [Rounded overflow hits](status.md#rounded-overflow-hits) ·
  [Prepared images](status.md#prepared-images) ·
  [Probe limits and runbook](../tooling/tools/litehtml-probe/README.md#retained-probe-limits) ·
  [Paint decision](snapshot/adr/0776-html-engine-layout-can-use-the-existing-paint-surface.md) ·
  [View decision](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md)
- **Sound assets.** The Showcase consumer fixture plays repeated prepared
  cues over Media playback and keeps recording active. The default output
  mixes the streams. An application can prepare PCM once and reuse it, so
  the cue API continues to accept prepared samples. Desktop audio device
  checks remain open. [Verification](status.md#ui-sounds-with-media-and-recording)

## Engine-backed HTML paint and resources

`HtmlLayoutView.of(html)` takes prepared HTML with embedded CSS. The
application may read a named `DocumentSource` before mounting the pane. It
owns file and network access, relative names and actions passed to `onLink`.
Use `isAvailable()` to choose a fallback such as `HtmlView`. Defer linked
stylesheets and `@import` until a consumer needs separate prepared styles.
[Staged guide](snapshot/components/content.md#engine-backed-html)

Reuse `images(ImageSource)` for prepared images. Pass the original image name
to a nonblocking resolver on the layout worker. The application can supply a
lookup over immutable, preloaded Goldberry images. Resolve a name once per
retained document and use the same image for intrinsic dimensions and paint.
Replace the input or resolver to refresh the prepared resources.

Use `Image.size()` for intrinsic dimensions at one raster pixel per CSS
pixel, as ordinary document pictures do. A prepared image must stay readable
on the layout worker. If it wraps a `PixelBuffer`, keep its backing storage
valid and leave the pixels immutable while the document retains it. Let
`Frame.drawImage` replay scalable images at the destination raster size.

Prepared-image acceptance checks

- Check the extent and pixels of a non-square image before and after a
  viewport resize. For a scalable image, verify intrinsic dimensions and a
  raster that matches the changed paint size.
- Use a map-only resolver with relative, URL-shaped and UTF-8 names. Check
  for one lookup per distinct name on the layout worker, including misses,
  with each name intact. Replace the resolver and check the new image.
- For a missing `img`, check the alt text. For an unresolved background
  image, check the paint beneath it.
- If the resolver throws or a callback exceeds the row budget, check that
  the failure reaches Java after the downcall and leaves the prior frame
  readable. Retain the decoded name and image in Java and keep any borrowed
  bytes within the callback.

Answer layout queries synchronously on the worker. Measure and paint text
with the same resolved Goldberry font. Start with one bundled face at the
requested sizes. Keep width reuse local to the document and include font
identity and shaping inputs if the font contract expands. Replay the ordered
paint batch through Goldberry for solid fills, uniform solid borders with
matching radii, linear gradients, non-repeating images and nested clips.
Document verified bounds for source and raster size, interaction records
and paint delivery.
[Private probe limits](../tooling/tools/litehtml-probe/README.md#retained-probe-limits)

Reject invalid inputs and oversized viewports before native layout. An
unsupported paint operation or a bound exceeded during layout fails that
request and closes its retained document. Report the failure through
`onFailure` on the UI thread. Keep the last completed frame visible during a
failed resize and suspend its link actions. The application can show an
error or choose `HtmlView` as a fallback. Use the report, article and invoice
for reflow checks and keep the unsupported paint cases in the promotion suite.

Before publication, verify the agreed paint and resource subset. Run the
named JDK 25 consumer with matching core renderers on all four classifier
targets. Exercise classifier discovery and the missing-classifier diagnostic
on each target. Include the litehtml and Gumbo licence notices in the classifiers.
Run Native Image checks for the targets documented as supporting it.
[View decision](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md) ·
[Classifier rehearsal](status.md#platform-classifier-rehearsal)

Record delivered behavior and checks in [status](status.md) and open work in
[TODO](TODO.md#content-modules).
