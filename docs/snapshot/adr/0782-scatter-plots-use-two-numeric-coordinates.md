# ADR-0782: Scatter plots use two numeric coordinates

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Scatter plot](../plots.md#scatter-plot) · [Verification](../../verification.md#scientific-plot-types-and-viewport)

## Context

Scientific measurements often arrive at uneven intervals. Several
measurements can share the same X coordinate. Dashboard line and bar charts
use category positions or a time axis, so their data model represents a
different relationship.

## Decision

Put scientific plot widgets in the optional `goldberry-plot` artifact. The
first widget accepts immutable pairs of finite doubles and gives X and Y
independent linear axes. It uses Goldberry's chart scale, ticks, and paint
pipeline. The application owns the measurements. The mounted plot owns the
point being read and uses the same painted coordinates for pointer selection
and display. Keyboard navigation follows the supplied point order, so
coincident points remain reachable.

## Consequences

Applications can keep the original measurement order and units. Uneven
intervals keep their proportions on screen. Applications that resolve
`goldberry-plot` can use the Java widget and its KDL catalogue through the
same module. It runs with the toolkit's existing native classifier.
