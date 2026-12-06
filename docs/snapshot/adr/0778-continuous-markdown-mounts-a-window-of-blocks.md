# ADR-0778: Continuous Markdown mounts a window of blocks

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Sectioned Markdown](0775-large-markdown-previews-mount-one-section.md)

## Context

The sectioned preview reduces first-frame styling and layout for large
documents. Scrolling continuously also needs a document-wide text order so
selection can cross content that has scrolled out of view. A Markdown block
can include wrapped prose, a list, a table or an image and its height depends
on the available width.

## Decision

Offer a continuous virtual viewport as an opt-in Java view. Keep the
existing renderer's block descriptions and word order for selection and
copy. Mount nearby top-level blocks, estimate heights for the others and
correct those estimates as blocks are measured at the current width.

## Consequences

The parsed model and selectable text still scale with the document. Styling,
layout and paint follow the mounted window. A single large top-level block
mounts as a unit. The scroll extent can change as new blocks are measured.
