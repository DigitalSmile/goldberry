# ADR-0770: Native protocols and GPU call tables have their own packages

- **Status:** Accepted
- **Date:** 2026-12-05
- **Relates to:** [Native projects](../../ARCHITECTURE.md#native-projects)

## Context

SDL's GPU command, pipeline and resource bindings have their own lifecycle and
review surface. The X11 and Wayland drag-out implementations each own a protocol
state machine. Shared drag values and device bindings have callers across those
groups. Native-image also identifies downcalls and upcalls by Java owner.

## Decision

Keep the SDL GPU downcall holders under `dev.goldberry.natives.sdl.gpu.calls`.
Preserve the `.calls` suffix used by metadata discovery and register the
unbound holders for build-time initialization. Open the native library at run
time. Put the X11 and Wayland drag-out
implementations and their focused tests in protocol-specific packages. Export
the two packages only to `dev.goldberry.core` and keep shared drag values in
the existing package. Register X11's foreign calls under their new owner.

## Consequences

Each protocol can keep its private types and helpers together. A future move of
a binding holder also needs to account for metadata discovery and initialization.
