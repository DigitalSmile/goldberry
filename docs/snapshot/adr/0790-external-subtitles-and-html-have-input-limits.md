# ADR-0790: External subtitles and HTML have input limits

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0468

## Context

The subtitle reader needs a complete file before parsing its cues. A network
source can omit its length or continue sending bytes indefinitely. The HTML
parser uses an explicit stack, but text extraction, tag queries and widget
construction recurse through the resulting tree.

## Decision

Limit external subtitle files to 16 MiB. Reject a larger advertised length
before reading and count the bytes received from every source. At the limit,
probe for one more byte to distinguish an exact fit from excess data. Close
the source on all exits. Embedded subtitle tracks have their own readers.

Keep at most 128 elements open in the Java HTML parser. After the usual
implied closes, a new element needing a slot at that depth closes the
innermost one and starts as its sibling. Void and self-closing tags do
not consume a slot.

## Alternatives considered

Trusting the advertised length leaves streams with unknown or inaccurate
lengths unbounded. Making only the HTML text and tag queries iterative
would leave widget construction exposed to the same depth.

## Consequences

An oversized subtitle file fails with an I/O error before it can replace
the current cues. Deep HTML keeps its elements and text in source order,
but nesting beyond the limit changes ancestry and can affect styling.
This recovery applies to parsed HTML. Applications building model trees
directly control their depth.
