# ADR-0798: Only watched files delay hot reload

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0051

## Context

Editors can replace a file by renaming a new one over it. Watching the
directory catches that save, but it also reports unrelated writes. A log
written every 50 ms can keep the directory from ever staying quiet for
120 ms.

## Decision

Keep the source names for each directory watch key. A matching creation
or modification starts or extends the quiet period. Treat an overflow the
same way because the lost events may include a save. Once the wait ends,
check every source in the original list. Close the watch service if any
registration or thread startup fails.

## Alternatives considered

A fixed delay from the first write can expire halfway through a long save.
Comparing file names across all directories would let a log in one
directory delay an unrelated file of the same name in another.

## Consequences

All sources still share a quiet period, so sustained writes to a watched
file can delay its peers. Checking all sources costs a read per file and
also catches changes whose events were lost. Restoring the last good text
clears a parse error without posting another callback.
