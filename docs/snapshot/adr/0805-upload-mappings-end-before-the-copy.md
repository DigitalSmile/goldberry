# ADR-0805: Upload mappings end before the copy

- **Status:** Accepted
- **Date:** 2026-12-12
- **Relates to:** ADR-0072, ADR-0731 and ADR-0732

## Context

Windows and raster textures can paint directly into an SDL transfer
buffer. The allocation can retain pixels across frames, but SDL requires
the CPU to [unmap the buffer before recording an upload](https://wiki.libsdl.org/SDL3/SDL_MapGPUTransferBuffer).
A fence protects the next write. It cannot extend the lifetime of the
previous mapping.

## Decision

Keep the allocation. End the paint loan before recording a copy, including
copies in an application's frame. Reject any mapped transfer buffer and
require [texture uploads](https://wiki.libsdl.org/SDL3/SDL_UploadToGPUTexture)
to start on a texel or compressed block boundary. Wait for submitted
copies before mapping the same storage again without cycling.

The frame loop asks the backend whether two loans share retained pixels.
By default, partial repaint requires the same view and the backend's
retention promise. An SDL composited window recognises consecutive loans
at the same size, even though each upload invalidates the old view.

## Alternatives considered

Staging every frame would keep a stable CPU view at the cost of an extra
copy of the damage. Using the old view after unmapping would leave a
pointer into memory the driver controls.

## Consequences

In-place painting needs a fresh mapping after each upload. A failed GPU
present borrows the raster again before copying its pixels for CPU
presentation. If the device cannot lend it again, the window requests a
fresh CPU frame. Caller-owned frames continue to use staging.
