# ADR-0776: HTML engine layout can use the existing paint surface

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [HTML view](../../../book/src/components/content.md#html-view)

## Context

An engine-backed document view needs layout and painting to agree on font
metrics, and needs to draw gradients and nested rounded clips. The native
content module design keeps a single copy of Goldberry's rasterizer in a
process. [Native content module decision](../../../book/src/adr/0190-a-content-module-brings-its-own-natives.md)

## Decision

Verify engine layout with an offline litehtml fixture and the existing
Goldberry font and paint APIs. Measure text with the same toolkit font that
paints it. Resolve CSS and image names through the host. Replay the engine's
rounded clips by intersecting masks on a layer before compositing that layer
into the destination.

## Consequences

The standalone CMake target owns the bridge used by the tests. Keep layout
queries synchronous when litehtml needs font metrics or image dimensions to
place content. Compare per-command drawing callbacks with one ordered paint
batch per frame through the same Goldberry replay path. The report benchmark
confirmed pixel parity and lower paint delivery cost. First-render totals
varied between runs. A bounded document-local width memo reduced layout
time on three offline documents. Retain widths across resize while their
shaping inputs match. The probe keys include exact text and size over one
fixed face. A production key needs the resolved font and its shaping
inputs. [Text width profile](../../../tooling/tools/litehtml-probe/README.md#profile-text-width-lookups)

Retain the parsed document across viewport changes. Recompute layout for
the new viewport and derive link fragments and semantics from that layout
so they follow the pixels. Join the live render tree to DOM order on each
layout, and intersect each wrapped link fragment with its rectangular clips.
Preserve the document's reading order when its geometry changes. Give link
destinations to the application. Keep one keyboard focus target per link and
key it by document identity so layout updates can keep focus. The keyboard
target uses the union of the fragments for focus presentation. Ask the same
layout to resolve pointer hits so higher elements can intercept the click.
Keep the native document on its layout worker. Hand the application the
finished raster and its interaction snapshot together, and close the
document on that worker.
Exercise the adapter in an optional platform classifier before offering the
engine to consumers. [Rendering probe](../../../tooling/tools/litehtml-probe/README.md)
