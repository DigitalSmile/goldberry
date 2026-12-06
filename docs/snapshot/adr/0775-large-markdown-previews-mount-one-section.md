# ADR-0775: Large Markdown previews mount one section

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Markdown view](../../../book/src/components/content.md#markdown-view)

## Context

The large-note benchmark spent more time styling and laying out thousands of
widgets than parsing the complete document. Markdown reference links can
depend on definitions far from the block that uses them. The measured list's
focus scope is designed for selecting rows. Document content needs keyboard
access to links and task controls inside the section.

## Decision

Offer an opt-in section preview over the fully parsed model. Build one
section's document widgets and expose section headings through a keyboard
navigator. Bound long runs of top-level blocks with additional sections.
Within each section, reuse the ordinary Markdown renderer and its input and
selection behavior.

## Consequences

Parsing still sees the complete document, including its link definitions. The
widget tree scales with the displayed section. Selection and copy in the
section preview cover that section. Applications can use the regular
`MarkdownView` when a document needs continuous scrolling and selection
across sections.
