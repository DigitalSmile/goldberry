# ADR-0786: Capture threads release their devices

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0719, ADR-0720 and ADR-0722

## Context

When an application closes a camera or recording, its wait for the capture
thread can time out or be interrupted. A callback can also request closure
on the capture thread itself. In each case a device read or a loan of native
memory may still be in progress.

## Decision

The opener owns the stream until the capture thread starts. It closes the
stream if setup fails. Once started, the capture thread releases the stream
as it exits. A caller requests a stop and can wait for a bounded time.

The SDL camera rejects new acquisitions after a close request. It returns
each borrowed frame to SDL before closing the device and releasing its
subsystem reference. Microphone listeners share the sample data for the
duration of a callback. Each call to `samples()` gets a separate read-only
view of the block so changes to its position or limit stay local.

## Alternatives considered

Releasing the device from the waiting thread can invalidate a live read.
Waiting indefinitely can hang a window or make a callback wait for itself.
Copying all samples for every listener would duplicate the audio data just
to isolate buffer cursors.

## Consequences

A stalled driver or a frame that a caller never returns can keep a device
open after `close()` returns. Listeners can consume a whole block independently
and still need to copy any samples they keep past the callback.
