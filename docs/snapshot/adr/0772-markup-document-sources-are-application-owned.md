# ADR-0772: Markup document sources are application-owned

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Markdown and HTML](../../../book/src/components/content.md)

## Context

An application can register reusable documents alongside its markup. A path or
URL in markup would require the toolkit to choose a resource scope, permissions
and an I/O lifecycle. Inflation can also run on the UI thread.

## Decision

Resolve `src=` through the typed `Named` registry. A `DocumentSource` returns
prepared text when the markup inflates. Require the author to choose between
`src=` and a positional document. Keep `bind=` as the live override, with the
resolved document as its fallback for a null value.

## Consequences

Applications pick the source location, caching and loading policy. Strict
markup catches unknown names and wrong types. A lenient preview can render an
unwired source as an empty document. A direct path or URL has meaning only if
the application registers that exact name.
