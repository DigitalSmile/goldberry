# 779. Resize timings compare acknowledged size transitions

Date: 2026-12-06

## Status

Accepted. Extends [ADR-0342](../../../book/src/adr/0342-a-window-is-resized-from-outside-and-the-run-says-what-it-cost.md).

## Context

The resize walk requests a new window size after each frame. Compositors
acknowledge those requests at different rates, so two runs with the same
frame limit can paint different sizes and different numbers of resize frames.

## Decision

Compare consecutive painted frames whose size transitions both runs have in
common. Use the acknowledged logical and physical sizes to match transitions
and count each transition once. Report paired medians for frame, paint and
present time. Keep the 300-frame completion check for the whole run.

## Consequences

The matched samples control for window geometry. Whole-run cadence still
captures effects such as resize-event coalescing and presentation pacing.
The comparison uses existing trace logs and can be repeated on any pair
recorded with the same screen, settings and hardware.
