# ADR-0783: Scientific plots share a fitted viewport

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Scientific plots](../plots.md) · [Verification](../../verification.md#scientific-plot-types-and-viewport)

## Context

Scientific plots display measurements with different kinds of geometry.
Scatter plots take pairs, histograms and box plots derive distributions, and
heatmaps and contours display regular scalar grids. Applications need common
viewport controls and access to the value represented by each kind of mark.

## Decision

Each plot supplies its data bounds, marks in data coordinates, and readings
with point, rectangle or segment geometry. The mounted surface applies one
viewport transform to drawing and inspection. The viewport pans and zooms
in fractions of the fitted axes. Keyboard zoom fixes the centre, and
pointer zoom fixes the data location under the pointer whenever the
fitted bounds allow it.

Keep the viewport and current reading in the mounted widget state. Changing
data fits the view again. Assign heatmap cells and contour levels colours on
the same scalar scale so they remain comparable when using the same grid.

## Consequences

The five plot types share keyboard and pointer controls. A data-specific
widget can describe its marks and readings in the supplied coordinate
system. The fitted bounds limit panning, and the 64× zoom limit keeps
inspection and axis rendering in a useful numeric range.
