# ADR-0800: Stream readers follow declared lengths

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0465 and ADR-0651

## Context

A server can answer an open-ended HTTP request with only part of a file.
The response has a last byte even when the total length is unknown. A WAV
writer on a pipe can leave the size of the audio data unset. In both cases
a single read may deliver only part of what the consumer needs.

## Decision

Keep the exclusive end of each HTTP range separately from the length of
the resource. After receiving the whole range, let the cache request its
next missing byte. A later response can supply the total, including a
`416` at the end of the file. A body that ends before its promised byte
count uses the reconnect policy.

Read WAV chunks in order. Skip the unconsumed bytes and the alignment
padding of each header chunk. When the data length is unknown, collect
at most one packet across reads and deliver only complete audio frames.
Keep exact reads for structures and audio of known length.

## Alternatives considered

Treating every partial response as a dropped connection makes normal
playback depend on the retry budget. Counting WAV bytes and rewinding
to copy them requires a seek as soon as a read replaces the input buffer.

## Consequences

An unknown HTTP total may cost one final request to establish the end.
An unsized WAV packet uses a temporary byte array that grows with the
input. A trailing fragment of a frame is discarded on that path. A
truncated packet with a declared length still fails.
