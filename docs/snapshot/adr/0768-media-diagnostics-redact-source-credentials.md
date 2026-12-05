# ADR-0768: Media diagnostics redact source credentials

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Tracks, subtitles and the network](../../../book/src/components/media.md#tracks-subtitles-and-the-network)

## Context

Media URLs can carry credentials needed for playback. The same URI is
available to the HTTP reader, playback status and application logs. A
temporary connection failure can expose a still-valid signature.

## Decision

Use credential-free source descriptions in errors intended for playback
status and logging. Keep the full URI for requests and structured access.
Treat wrapped exception text as diagnostic output too.

## Consequences

Applications can share playback errors without disclosing URL credentials.
Remote diagnostics keep the origin and a known HTTP status. They omit the
path, query and fragment, so debugging those values requires the original
source supplied by the application.
