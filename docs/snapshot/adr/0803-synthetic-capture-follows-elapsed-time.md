# ADR-0803: Synthetic capture follows elapsed time

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0719 and ADR-0560

## Context

A test may advance a camera or microphone in one step or in many small
steps. At 60 pictures per second, rounding each period to the nearest
nanosecond puts the sixtieth picture past the one-second mark. At 44.1 kHz,
rounding each millisecond to 44 audio frames loses a frame every 10 ms.

## Decision

Count complete pictures or audio blocks at the start and end of each
advance. Deliver the difference, using the camera's rate fraction or the
microphone's sample rate. Record elapsed time before calling listeners so
a nested advance counts only its own interval. Check camera status before
each picture and return the count actually shown.

Use the picture's zero-based frame number for both its timestamp and the
test card's animation. Timestamp a microphone block at the end of its
last frame. Convert to whole nanoseconds only at those boundaries.

## Alternatives considered

Carrying whole frames between calls still loses fractional frames.
Adding rounded timestamps accumulates error even when the frame count
is correct. Floating-point arithmetic can move a deadline to the other
side of an exact boundary.

## Consequences

Tests can partition elapsed time without changing the sequence. Camera
counts use wide integer arithmetic for arbitrary rate fractions. Audio
conversions split whole seconds from the remainder so long recordings
work whenever the result fits. A negative step or an unrepresentable
advance leaves the previous clock value intact.
