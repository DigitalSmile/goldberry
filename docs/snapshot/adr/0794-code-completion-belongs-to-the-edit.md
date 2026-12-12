# ADR-0794: Code completion belongs to the edit

- **Status:** Accepted
- **Date:** 2026-12-12
- **Amends:** [ADR-0273](../../../book/src/adr/0273-a-code-is-a-string-and-the-boxes-are-a-drawing.md)

## Context

A form can keep a code field mounted while it changes the number of boxes
or switches from letters and digits to digits only. The field may already
hold a partially typed code. Some applications submit the form when the
last box fills.

## Decision

When the configuration changes, filter the held code through the new type
before fitting it to the new length. A rebuild emits no user events.
For a user edit, compare the previous and next code against the current
box count. Report `change` first and report `complete` only when the edit
took the field from incomplete to full.

## Alternatives considered

A separate completion flag duplicates the state of the code and can
remain set when more boxes appear. Clearing the whole code on a type
change would discard usable input. Truncating before filtering would
discard the final digit of `A1B23` when switching to three digits.

## Consequences

The user can finish an expanded code and receive a second completion.
Reducing the number of boxes can leave a full field without submitting it.
The application owns any action it wants to take on a configuration change.
