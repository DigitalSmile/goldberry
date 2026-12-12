# ADR-0787: Text menus recheck the current field

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0631 and ADR-0735

## Context

A model can lock a field or change its text while a context menu stays open.
Spelling suggestions can also arrive after a model update. A replacement
word can fit exactly in the old range.

## Decision

Each stock menu action checks the field's current permission before running.
A spelling action also checks that the original word still occupies the same
range and has the same boundaries. All three editors use the same menu check.
The field still owns the edit and its undo history.

Spell checker failures can echo the word in an exception. Warnings identify
the operation, locale and exception class. The word and exception message
stay out of the log.

## Alternatives considered

Closing the menu on every model update would discard useful suggestions
after unrelated edits. Refreshing the menu alone would leave old callbacks
free to act.

## Consequences

An enabled row can safely do nothing when the field has changed. Choosing
a spelling suggestion can scan the current line again without asking the
dictionary a second time.
