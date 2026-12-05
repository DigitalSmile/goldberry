# ADR-0769: SVG views size drawings before rasterizing

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [SVG view](../../../book/src/components/drawing.md#svg-view)

## Context

The view needs the SVG's authored dimensions to lay out the widget. Drawing
at those dimensions during loading can exhaust the raster budget for an
image whose destination is only a thumbnail. A stream-size check also needs
to happen before allocating the full input.

## Decision

Read SVG files and resources within the document byte limit. Use the SVG's
dimensions as layout metadata and let the view draw a scalable image at the
destination size. Any fallback raster used before that draw stays bounded.

## Consequences

Large authored dimensions work in small viewports. Destination rasters still
obey the renderer's size limit. Oversized files fail through the ordinary
load-error path before native parsing.
