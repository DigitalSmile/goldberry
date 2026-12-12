# ADR-0793: Word edits preserve whole graphemes

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0167 and ADR-0332

## Context

Java's word iterator can put a boundary between the two regional indicators
that form a flag. The character iterator treats the flag as one grapheme.
An application can also supply a UTF-16 offset inside a grapheme when it
creates a selection. Deleting at either boundary can leave a fragment.

## Decision

Clamp both selection offsets in `TextEdit` and move an interior offset to
the start of its grapheme. Keep the direction of the selection. Use the
root locale to find words, then expand ranges to whole graphemes before
selecting or deleting. Include trailing whitespace in forward word movement
as before.

Use the same positions for marked text. Determine the range to remove in
the original text. Deleting a space between two regional indicators can
join them into a flag and move the resulting caret to its start.

## Alternatives considered

Checking only pointer hits would leave application edits exposed. Snapping
both ends of a word backwards could turn a forward step into an empty range.
Inferring the deleted range from the new caret could remove a different
character when the surviving text forms a new grapheme.

## Consequences

Offsets still use Java string indices. Several offsets can resolve to the
same caret position. The JDK indexes the text passed to the character
iterator, so the editor checks only the affected hard line and skips the
iterator between ordinary ASCII characters. A CRLF pair stays together.
