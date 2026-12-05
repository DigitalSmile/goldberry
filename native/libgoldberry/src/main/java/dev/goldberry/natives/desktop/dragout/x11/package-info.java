/// Outbound XDND drags on SDL's X11 display. The source runs on the UI thread
/// and receives target replies through SDL's X11 event hook. Exported to the
/// core module for the SDL backend.
///
/// Read more: [Dragging out of the window](https://goldberry.dev/docs/guide/input.html#dragging-out-of-the-window).
@NullMarked
package dev.goldberry.natives.desktop.dragout.x11;

import org.jspecify.annotations.NullMarked;
