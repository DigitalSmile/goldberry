# Document views and UI sound

## First implementation

1. Let `html-view` and `markdown-view` resolve `src=` through the application's
   `Named` registry. A registered `DocumentSource` supplies prepared text at
   inflation. Preserve the existing `bind=` override and keep I/O in
   application code.
2. Expose a code highlighting provider for named Markdown fences and HTML
   code blocks. Apply CSS colors to ranges of existing text.
3. Add a core API for preloaded, short PCM effects. Reuse SDL audio on a
   bounded worker.

## Rendering follow-ups

- **Large Markdown previews.** Start with a heading navigator and one mounted
  section. The continuous viewport uses a measured window and keeps the full
  document text order for selection. It supports Tab traversal to distant
  links and tasks. Revisit incremental parsing if parsing becomes a live
  preview bottleneck.
  [Viewport decision](snapshot/adr/0778-continuous-markdown-mounts-a-window-of-blocks.md)
- **Engine-backed HTML.** The view measures and draws text with the
  bundled font and resolves prepared images in the host. A document-local
  width memo avoids repeated font lookups. The mounted widget owns the layout
  worker and delivers the pixels,
  semantics and link fragments together on the UI thread. The pane sends
  primary clicks to litehtml's hit test on the worker. Rectangular and rounded
  overflow clips and stacking order determine the winning target. The UI
  delivers the original destination while the frame is current, including
  pointer activation for `aria-hidden` anchors. The pane supports nested
  landmarks and links without author IDs. The public Java view uses an opt-in
  classifier.
  [Paint decision](snapshot/adr/0776-html-engine-layout-can-use-the-existing-paint-surface.md) ·
  [View decision](snapshot/adr/0777-engine-backed-html-is-an-explicit-view.md)
- **Sound assets.** The default output mixes cue and Media playback streams.
  An application can prepare PCM once and reuse it, so the cue API continues
  to accept prepared samples.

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

Retain the decoded name and image in Java and keep any borrowed bytes
within the callback.

Answer layout queries synchronously on the worker. Measure and paint text
with the same resolved Goldberry font. Start with one bundled face at the
requested sizes. Keep width reuse local to the document and include font
identity and shaping inputs if the font contract expands. Replay the ordered
paint batch through Goldberry for solid fills, uniform solid borders with
matching radii, linear gradients, non-repeating images and nested clips.
Document the bounds for source and raster size, interaction records and
paint delivery.
[Private probe limits](../tooling/tools/litehtml-probe/README.md#retained-probe-limits)

Reject invalid inputs and oversized viewports before native layout. An
unsupported paint operation or a bound exceeded during layout fails that
request and closes its retained document. Report the failure through
`onFailure` on the UI thread. Keep the last completed frame visible during a
failed resize and suspend its link actions. The application can show an
error or choose `HtmlView` as a fallback. Include the litehtml and Gumbo
licence notices in the classifiers.

[Project verification](verification.md#document-views-and-ui-sound-checks)
