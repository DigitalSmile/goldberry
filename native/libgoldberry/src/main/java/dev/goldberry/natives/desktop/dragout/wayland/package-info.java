/// Outbound Wayland drags on SDL's data device. The backend drives the drag
/// queue on the UI thread, while a worker writes the selected data to the target.
/// Exported to the core module for the SDL backend.
///
/// Read more: [Dragging out of the window](https://goldberry.dev/docs/guide/input.html#dragging-out-of-the-window).
@NullMarked
package dev.goldberry.natives.desktop.dragout.wayland;

import org.jspecify.annotations.NullMarked;
