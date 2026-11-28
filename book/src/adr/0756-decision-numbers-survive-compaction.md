# ADR-0756: Decision numbers survive compaction

- **Status:** Accepted
- **Date:** 2026-11-28
- **Relates to:** [recording decisions](0001-record-architecture-decisions.md)

## Context

The log accumulated hundreds of entries about individual widget fixes, CI
runs and examples. Readers needed to see the design choices in force. Many
records were already cited by number in the project and downstream.

## Decision

Keep the number and filename of each retained record. Group the index by
subject and list retired numbers in a small register with links to the
original history. Preserve exact historical links using the commit that
contained the records. Allocate the next number after all published,
staged and retired numbers.

## Alternatives considered

Renumbering would shorten the list of IDs and invalidate existing
citations. Keeping a stub for every retired record would preserve the old
paths and leave the directory crowded with documents whose only purpose
was redirection.

## Consequences

A number still identifies one decision. The active index has gaps, and
historical citations may need a permalink. The repository checks that each
allocated number is either in the active log or reserved in the register.
