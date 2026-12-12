# ADR-0807: Background rasters follow the latest view size

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0743

## Context

Two boxes can draw the same SVG at different sizes. A window resize can
also request dozens of sizes for one box while its first draw is running.
The cache budget limits finished rasters, but each pending draw needs its
own pixels and can wake every window on completion.

## Decision

Run one background draw per document. Keep the latest requested size
for each view, identified by the retained box or window and the order of
scalable draws in that painter. Share a result among all views still
waiting for that size. Discard a superseded result without waking the
windows. Keep the existing immediate path for inexpensive draws.

Compare the requested pixel count with the whole cache budget before
scheduling work. Scale a previous or natural raster above that limit.
Remember a refused size as a cache miss that consumes the requested
budget until eviction. This avoids retaining the natural image a second
time and retrying a failed draw on every repaint.

## Alternatives considered

A single pending size per document lets one view displace another.
Evicting an oversized raster on arrival still allocates the pixels and
can trigger an endless cycle of repaints and fresh requests.

## Consequences

Resizing can leave an older raster visible until a requested size finishes.
Reordering draws within a painter can change which request survives a
resize. The next paint still looks up pixels by document and size.
The 64 MiB budget covers the shared raster cache. Applications still own
their original images.
