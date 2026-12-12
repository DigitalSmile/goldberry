# ADR-0806: Window ownership stays within one backend

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0102, ADR-0232 and ADR-0342

## Context

Each backend tracks its own windows. When an owner closes, the backend
uses that list to find its popups and child windows. Two sessions can use
the same window class while keeping separate lists. An owner from the
other session cannot close a child it never sees.

## Decision

Require an open owner from the same backend instance before creating a
popup. A top-level child's parent must also be a top-level window. Check
these conditions before changing the current relationship or asking SDL
to change it. A null parent still detaches the child.

The headless event pump only updates the size of an open window that
belongs to it. Apply the logical size carried by each resize event before
calling the handler. This also applies to popups.

## Alternatives considered

A type check accepts windows belonging to another instance. Keeping one
pending size per window also loses information when several requests or
a simulated drag arrive before the next pump.

## Consequences

Rejecting a parent preserves the existing modal relationship. Closing
the original owner still closes its children. A simulated drag updates
the size immediately and queues its own event, so earlier queued requests
cannot overwrite the drag's final size.
