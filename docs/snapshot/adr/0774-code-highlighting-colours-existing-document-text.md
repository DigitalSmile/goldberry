# ADR-0774: Code highlighting colours existing document text

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Markdown styling](../../../book/src/components/content.md#styling)

## Context

HTML and Markdown views share rich text selection and copy. A tokenizer can
identify code ranges, while the application and theme choose their colours.
Splitting code into separate widgets would change its shaping and selection.

## Decision

Use a service for token ranges in named code blocks. Give the painter colour
spans over the existing line and use CSS variables to resolve token colours.
Check each provider's ranges before handing them to the painter. Try the next
provider when a result is empty or contains an invalid span. Paint plain code
when no provider supplies valid ranges.

## Consequences

Tokenization can grow independently of the document parser and the toolkit's
native dependencies. Highlighted code still occupies one selection entry per
line, and changing a token colour keeps its text and offsets intact.
