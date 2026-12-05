# ADR-0766: The UI loop drains bounded work per turn

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Rendering pipeline](../../../docs/ARCHITECTURE.md#5-rendering-pipeline)

## Context

The desktop loop shares one thread between platform input, timers and work
posted by background threads. Continuous posting can keep a drain from
finishing. A timer callback can also throw after its peers have been removed
from the queue.

## Decision

Each UI drain executes a bounded batch in queue order. It signals the loop
again when work remains. Timer callbacks leave unattempted due work in the
queue if a callback throws. A later turn can continue with that work.

## Consequences

Platform events get a turn during a burst of worker posts. A batch that
reaches the limit may carry callbacks into the next turn. Throwing timers
continue to report their failure to the loop owner.
