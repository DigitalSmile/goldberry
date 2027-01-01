# Desktop drag-out follow-ups

Use the Showcase Input screen to exercise file and image drags and inspect
the outcome sent back to the source.
[Input guide](../book/src/guide/input.md#dragging-out-of-the-window)

## File lifetime

An external application may read an offered file after it reports a
successful drop. Keep generated PNGs and Showcase exports available
until the source process exits. The Showcase uses a new private
directory for each drag, preserving the displayed filename and any
earlier copy. The process only registers files and directories it
created. It rechecks the contents
before cleanup so an edited or replaced file can remain. An application
supplying its own paths still owns them.
[File ownership](snapshot/adr/0861-application-migrations-preserve-jdk-behavior.md#process-owned-paths)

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
