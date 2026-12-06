# ADR-0773: The application owns short sound playback

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Windows, popups and the host](../../../book/src/guide/windows.md#closing)

## Context

Widget actions can use a short sound as feedback. Opening an audio device and
feeding a native stream can block. An application can also have independent
media playback or recording sessions.

## Decision

Expose an application-owned player in core and accept immutable, preloaded
PCM clips. Submit cues to a bounded queue and use one worker-owned SDL stream
per player. Acquire and release an SDL audio reference on the application
main thread. Close the player when its owner shuts down.

## Consequences

An action can submit a cue without opening a device on the UI thread. The API
reports queue admission, since actual playback depends on the device. Core
has no dependency on the optional media module and uses the existing native
ABI.
