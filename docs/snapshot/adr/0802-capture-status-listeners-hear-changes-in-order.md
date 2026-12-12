# ADR-0802: Capture status listeners hear changes in order

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0719 and ADR-0796

## Context

A camera listener can close the camera as soon as it becomes active.
A recording listener can resume a paused recording. Calling listeners
recursively lets the next listener hear those changes in reverse order.

## Decision

Update the status immediately and snapshot its listeners. Finish
delivering the current change to that snapshot before starting another.
Log a failing listener and keep delivering to the others.

Recording already serializes status changes under its monitor and uses
the existing notification queue there. A camera feed records the change
and queues its delivery under the feed lock. The first writer drains
the queue outside that lock, including changes submitted by other threads
during a callback.

## Alternatives considered

Holding the camera lock during callbacks could block a close on another
thread that the callback waits for. Posting notifications to the UI thread
would change where capture callbacks run and require a running UI loop.

## Consequences

Listeners that need the state for a particular transition use their
argument. Reading the device's current status can already give a later
value. New subscriptions begin with the next change. Slow listeners
delay subsequent deliveries.
