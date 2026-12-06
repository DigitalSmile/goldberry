# Content module implementation plan

Build interactive diagrams first and a spreadsheet grid second. A ticket approval workflow provides a small first application for diagrams. A configuration matrix exercises the spreadsheet behaviors that the existing row-oriented table leaves to applications. Module and KDL names below are proposed.

## 1. Interactive diagrams

**`goldberry-diagram` · `diagram-view`**. Give the application an immutable graph of nodes and directed edges with stable IDs, labels and supplied positions. Keep workflow concepts such as approval and rejection in the application model. A later automatic layout provider can produce the same positions.

1. Draw edges, arrowheads and labels on the existing 2D canvas. Use one coordinate transform for painting, hit testing, pan, zoom and fit-to-view. Give keyboard users a way to focus each node and bring it into view. [Canvas guide](../book/src/components/drawing.md#canvas)
2. Bind the graph and selected node to the view. Report activation by node ID. Preserve focus and the viewport when the model changes a label or the active step.
3. Build a Showcase approval flow with a decision, an approval branch and a rejection loop. A detail panel displays the selected step. Once the property grid is available, use it to edit the label and timeout. [Widget plan](widget-expansion-plan.md)

## 2. Spreadsheet grid

**`goldberry-sheet` · `sheet-view`**. Start with an application-supplied cell model, rectangular selection and editing. Formula evaluation and workbook import can be separate follow-ups. Goldberry's existing table provides a precedent for row virtualization and deliberately gives focus to a whole row. [Table design](../book/src/adr/0214-a-table-is-a-list-with-columns.md)

1. Virtualize rows and columns. Track the active cell and selection in model coordinates so they survive scrolling and recycling. Implement arrow navigation, Shift to extend a range, and scroll-to-cell.
2. Add a cell editor and TSV clipboard support. Submit a rectangular paste as one proposed edit so the application can validate or reject the whole operation.
3. Build a configuration matrix with editable values and a read-only column.

## Subsequent modules

These candidates can progress independently once a consuming application supplies a representative document or dataset.

| Proposed module | First implementation |
|---|---|
| `goldberry-maps` | Draw application-supplied raster tiles, route polylines and selectable markers. Fetch and cache visible tiles outside the paint path. |
| `goldberry-epub` | Resolve the chapter order, table of contents and chapter-relative assets in a reflowable EPUB. Feed chapters to the existing HTML view. Store reading position using a chapter and an anchor within it. |
| `goldberry-model3d` | Load a documented subset of static GLB meshes and materials onto `canvas3d`. Add orbit, fit-to-model and mesh picking. |

## Existing proposals

Extend the proposed **code view** with a **diff viewer** once line layout, wrapping, selection and copy work in the read-only view. Build unified mode first, then side-by-side mode with synchronized scrolling and next-change navigation. [Code view proposal](content-widgets.md#5-code-view)

The optional **PDF engine** has its own implementation plan. Its first
milestone is an attachment thumbnail rendered from Java-interpreted page
content using Goldberry's existing rasterizer. [PDF engine plan](pdf-engine-plan.md)

The optional `goldberry-plot` module provides scatter plots, histograms,
heatmaps, contours and box plots. The plots share inspection, pan and zoom.
Spatial indexing for large datasets and terminal emulation remain open work.
[Scientific plotting](content-widgets.md#4-scientific-plotting) ·
[Content worklist](TODO.md#content-modules)

The optional `goldberry-math` module lays out fractions, roots, scripts and
matrices. It provides `math-view`, baseline metrics for custom drawing and
opt-in Markdown rendering. [Guide draft](snapshot/math.md) ·
[Verification](verification.md#tex-formulas-and-markdown)

## Delivering a module

Follow the existing optional artifact layout. Give each new view Java and KDL examples and a Showcase example. [Module inventory](content-widgets.md) · [Verification](verification.md#widget-development-checks)
