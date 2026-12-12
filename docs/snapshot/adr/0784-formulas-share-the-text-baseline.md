# ADR-0784: Formulas share the text baseline

- **Status:** Accepted
- **Date:** 2026-12-06
- **Relates to:** [Guide draft](../math.md) · [Verification](../../verification.md#tex-formulas-and-markdown)

## Context

A fraction in a paragraph needs space above and below the same baseline as its
neighbouring words. The existing paragraph engine already wraps inline images,
places bidirectional runs, and records the ranges used by selection.

## Decision

A drawable inline object carries its own advance, ascent, descent and paint
callback. Paragraphs use one object-replacement character for the object and
include both vertical metrics when laying out the line. An image supplies its
height as ascent. A TeX layout supplies the metrics it obtained by composing
shaped text and drawn rules.

`goldberry-math` parses a bounded TeX subset in Java. It uses Goldberry's
fonts, shaping and drawing in standalone `math-view`. An explicit Markdown
extension preserves TeX source in the document model. The Markdown view
discovers a renderer through a service. Formula selection uses the visual
bounds of the object and copies the original delimited source.

The renderer keeps inline formula paragraphs in its bounded shaping cache.
The key includes TeX source, font, typography, direction and text scale.
Reusing the paragraph preserves span identity when surrounding text is
joined. Colour is applied at paint time. A widget can outlive the renderer
and its font resources, so the renderer owns the cached painter.

Named symbols use an immutable table. Its factory call specifies both type
arguments so javac can check each entry against a known type.

## Alternatives considered

An inline raster image could share the wrapping path, but would need
separate pixel buffers for text size, device scale and colour. A callback
keeps the glyphs and rules in the same frame and gives the line its exact
baseline metrics.

## Consequences

The standalone module can run with the toolkit alone. Markdown can parse and
copy the source without a renderer on the module path. Unsupported commands
and malformed expressions preserve a readable literal preview. Applications
can inspect the parser diagnostic through the Java API.
