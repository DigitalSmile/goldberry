# Content module implementation plan

Build interactive diagrams first and a spreadsheet grid second. A ticket approval workflow provides a small first application for diagrams. A configuration matrix exercises the spreadsheet behaviors that the existing row-oriented table leaves to applications. Module and KDL names below are proposed.

## 1. Interactive diagrams

**`goldberry-diagram` · `diagram-view`**. Give the application an immutable graph of nodes and directed edges with stable IDs, labels and supplied positions. Keep workflow concepts such as approval and rejection in the application model. A later automatic layout provider can produce the same positions.

1. Draw edges, arrowheads and labels on the existing 2D canvas. Use one coordinate transform for painting, hit testing, pan, zoom and fit-to-view. Give keyboard users a way to focus each node and bring it into view. [Canvas guide](../book/src/components/drawing.md#canvas)
2. Bind the graph and selected node to the view. Report activation by node ID. Preserve focus and the viewport when the model changes a label or the active step.
3. Build a Showcase approval flow with a decision, an approval branch and a rejection loop. A detail panel displays the selected step. Once the property grid is available, use it to edit the label and timeout. [Widget plan](widget-expansion-plan.md)

**Acceptance.** Pan and zoom, click a node, then reach the same node by keyboard. Both interactions must report its ID. Update the workflow while it is zoomed in and verify that the same step remains selected, its label updates, and the back edge still points to the correct node.

## 2. Spreadsheet grid

**`goldberry-sheet` · `sheet-view`**. Start with an application-supplied cell model, rectangular selection and editing. Formula evaluation and workbook import can be separate follow-ups. Goldberry's existing table provides a precedent for row virtualization and deliberately gives focus to a whole row. [Table design](../book/src/adr/0214-a-table-is-a-list-with-columns.md)

1. Virtualize rows and columns. Track the active cell and selection in model coordinates so they survive scrolling and recycling. Implement arrow navigation, Shift to extend a range, and scroll-to-cell.
2. Add a cell editor and TSV clipboard support. Submit a rectangular paste as one proposed edit so the application can validate or reject the whole operation.
3. Build a configuration matrix with editable values and a read-only column. Test a paste across that boundary and a successful copy/paste round trip that includes empty cells. Instrument cell requests on a large synthetic sheet to verify that scrolling reads a bounded window on both axes.

## Subsequent modules

These candidates can progress independently once a consuming application supplies a representative document or dataset.

| Proposed module | First implementation | Acceptance fixture |
|---|---|---|
| `goldberry-maps` | Draw application-supplied raster tiles, route polylines and selectable markers. Fetch and cache visible tiles outside the paint path. | Pan and zoom an offline route map. A marker stays aligned with its route, selection reports its ID, and a missing tile leaves adjacent tiles usable. |
| `goldberry-math` | Lay out a documented TeX subset with fractions, roots, scripts and matrices. Expose inline baseline metrics and a standalone display view, then integrate with Markdown. | Render a fraction between two words and a matrix in a display block. Check baseline alignment at two text sizes and a readable fallback for an unsupported command. |
| `goldberry-epub` | Resolve the chapter order, table of contents and chapter-relative assets in a reflowable EPUB. Feed chapters to the existing HTML view. Store reading position using a chapter and an anchor within it. | Open an offline manual, follow a cross-chapter link with a relative image, resize the window, and reopen at the saved passage. |
| `goldberry-model3d` | Load a documented subset of static GLB meshes and materials onto `canvas3d`. Add orbit, fit-to-model and mesh picking. | Open a two-part model, fit both parts in view, orbit and select the rear part by its ID. Verify a useful message when a required asset feature is unsupported. |

## Existing proposals

Extend the proposed **code view** with a **diff viewer** once line layout, wrapping, selection and copy work in the read-only view. Build unified mode first, then side-by-side mode with synchronized scrolling and next-change navigation. Test an insertion, a deletion and a wrapped replacement against the same pair of source files. Both modes should visit the same changes in order. [Code view proposal](content-widgets.md#5-code-view)

The optional **PDF engine** has its own implementation plan. Its first milestone is an attachment thumbnail rendered from Java-interpreted page content using Goldberry's existing rasterizer. Scientific plotting and terminal emulation also have work items. [PDF engine plan](pdf-engine-plan.md) · [Content worklist](TODO.md#content-modules)

## Delivering a module

Follow the existing optional artifact layout. Give each new view Java and KDL examples, a Showcase fixture, and tests for model changes and keyboard behavior. Verify KDL discovery from a consuming application on the module path. For a module that introduces a native dependency, verify its classifier packaging and native-image launch before publishing it. [Module inventory](content-widgets.md) · [Testing](testing.md)
