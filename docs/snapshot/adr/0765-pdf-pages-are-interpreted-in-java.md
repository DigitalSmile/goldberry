# ADR-0765: PDF pages are interpreted in Java

- **Status:** Accepted
- **Date:** 2026-12-05
- **Supersedes:** [ADR-0690](../../../book/src/adr/0690-pdf-stays-parked-until-pdfiums-provenance-is-decided.md)

## Context

Tessera needs page images for attachments and whiteboards. The previous
proposal deferred PDF support while Goldberry considered a PDFium source
build or redistributing verified binaries. The first consumer can use a
single-page thumbnail and can report which attachments it cannot preview.

## Decision

Implement a read-only, AWT-free PDF engine in the optional `goldberry-pdf`
artifact. Java owns object resolution, stream interpretation and positioned
text. Goldberry's existing rasterizer draws the interpreted pages. The PDF
module adds neither a PDF-specific native classifier nor a dependency on
`java.desktop`. Start with a documented subset and report unsupported page
features explicitly. The application owns the document and link policy.

## Alternatives considered

PDFium would supply wider initial coverage at the cost of a new native
dependency, its build or binary provenance, and per-target updates.
PDFBox's stock rasterizer reaches Java2D. OS renderers would require a
different integration on each desktop and agreement on text and hit geometry.

## Consequences

The base toolkit keeps its current dependency graph. PDF consumers use the
same parser and feature profile across desktops. Goldberry takes responsibility
for PDF correctness, bounded processing and conformance fixtures. A document
may contain a page the first releases cannot preview. Extend coverage against
real attachment fixtures and publish the supported profile with the viewer.
