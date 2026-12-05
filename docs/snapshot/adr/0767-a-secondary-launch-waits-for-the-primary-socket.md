# ADR-0767: A secondary launch waits for the primary socket

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Opening links and one running copy](../../../book/src/guide/windows.md#opening-links-and-one-running-copy)

## Context

The primary process acquires the single-instance lock before binding its
forwarding socket. A second launch can see the lock during that interval or
while the primary is releasing it. One connection attempt can then drop a
document-open request.

## Decision

Allow a bounded handoff wait. Retry lock acquisition and connection setup
before any arguments have been sent. A launch that acquires the lock can
take ownership. Once a connection reaches the write, attempt the handoff
once.

## Consequences

A launch in the startup window can deliver its arguments or become the
primary. A permanently unavailable listener produces an error after the
bounded wait. Failed writes are surfaced because the sender cannot tell
how much the other process received.
