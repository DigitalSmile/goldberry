# Desktop drag-out follow-ups

Operating-system drag sources for X11, Wayland, Windows and macOS shipped in
2026.3. The Showcase Input screen exercises files, images and the outcome sent
back to the source. The guide covers the public API and platform limits.
[Input guide](../book/src/guide/input.md#dragging-out-of-the-window)

## X11

The XDND source transfers data up to the X server's single-request limit.
Implement incremental selection transfer (INCR), an ARGB drag image and cursor
feedback for the target's accepted action.
[X11 source decision](../book/src/adr/0714-a-drag-leaves-through-the-platform-s-own-source.md)

## Wayland

A drag uses SDL's data device. SDL's own target must recognize the offered data
for Goldberry to receive in-window drag updates. An offer containing only a
custom MIME type still needs an in-app target path. App-to-app drops,
incoming external drops and the clipboard share the seat and data device.
[Wayland source decision](../book/src/adr/0716-a-wayland-drag-starts-from-sdl-s-own-seat.md)

[Project verification](verification.md#native-drag-out-checks)
