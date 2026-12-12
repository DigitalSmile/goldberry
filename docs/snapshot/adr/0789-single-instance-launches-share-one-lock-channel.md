# ADR-0789: Single-instance launches share one lock channel

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0683 and ADR-0767

## Context

On POSIX, closing another channel to the same file can release the process's
lock. A second launch in the same JVM could therefore leave a running window
without its lock. Across processes the same relative path can also name two
different files.

## Decision

Keep a local owner for each real directory path. Serialize changes of
ownership and close any losing channel before leaving that section. A local
launch uses the owner's existing socket, preserving the same ordering and
message format as other launches. Connect, retry and send outside the
registry lock. Keep the file lock through socket removal and release it
even when removal fails.

The launcher resolves existing file arguments to absolute file URIs before
handoff. Direct users of `SingleInstance` retain their raw arguments. The
sender checks the count and UTF-8 sizes before connecting. The receiver
accepts only complete messages and limits each transfer to two seconds.
Closing the claim ends an active read and suppresses queued deliveries.

## Alternatives considered

Calling the listener directly in the same JVM could let a local launch
overtake an earlier socket message. Retrying a partial write could open a
document twice. Sending the working directory would require a protocol
change for an interpretation that belongs to the launcher.

## Consequences

An incomplete sender can delay later launches until its deadline. The
sender holds the encoded arguments until it finishes writing. The wire
format remains compatible with existing applications.
