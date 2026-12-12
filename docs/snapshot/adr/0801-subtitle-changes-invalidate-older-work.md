# ADR-0801: Subtitle changes invalidate older work

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0468

## Context

The demux thread selects embedded tracks and parses their packets. It
can be waiting for the next packet when the user hides captions or loads
a subtitle file. A packet from the previous track can also finish parsing
after the file's cues are already visible.

## Decision

The subtitle timeline owns both the active source and its cues. Hiding
captions or installing a successfully parsed file replaces them together
and advances a revision. A queued track request records the revision.
The demux thread checks it before preparing the subtitle track and again
under the timeline lock before publishing the selection. Audio and video
switches are independent of that revision.

Each embedded selection has its own identity. Parse packets outside the
lock. Under the lock, add a cue only if the selection that supplied its
packet is still active.

## Alternatives considered

Sending every change through the demux thread would delay hiding captions
until a blocked read returns. Clearing a pending request alone misses
work the thread has already taken. A track number can be reused when the
user returns to a previous language.

## Consequences

Files and hidden captions take effect immediately. A failed file read
leaves the previous choice in place. Work already underway can finish,
including a seek requested during track preparation, but cannot restore
the previous choice or mix its cues into the new timeline.
