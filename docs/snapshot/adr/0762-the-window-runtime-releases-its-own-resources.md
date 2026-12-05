# ADR-0762: The window runtime releases its own resources

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

Desktop applications can keep capture or media resources alive while their
window loop ends. The window backend initializes SDL video. Process-wide SDL
shutdown also destroys subsystems held separately by those resources. Partial
startup and unfinished UI completions need a defined end as well, since the
same Java process can launch another window runtime.

## Decision

Release the SDL video reference when the backend closes. SDL manages video's
implied events reference. Keep partial application startup inside the launcher
cleanup scope and run resource cleanup when application callbacks throw.

When an event loop closes permanently, cancel unfinished asynchronous results.
This settles shared caches waiting for those results. Stopping a loop still
lets it be driven again and preserves the work queued for its next run.

## Alternatives considered

Process-wide shutdown would require the window runtime to own the complete
SDL lifetime, including independent audio and camera users. Keeping pending
results across permanent close would require the next runtime to take over
work scheduled on a queue it never owned.

## Consequences

Applications can close windows without invalidating independently acquired
SDL subsystems. Work cancelled with a window loop may be requested again by
the next runtime. Successful asynchronous completions still deliver on the UI
thread during the owning loop's life.
