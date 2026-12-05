/// Shared drag data and callbacks for drags that leave the application.
///
/// [DragData] supplies the types and bytes a target asks for.
/// A [DragSourceListener] hears where the pointer is over the application's own
/// windows and how the drag ended. The macOS, Wayland, Windows and X11 packages
/// implement their respective drag protocols.
///
/// Not exported to applications: `:core`'s sdl3 backend is the only caller.
///
/// `@NullMarked`, which puts this package under NullAway.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@NullMarked
package dev.goldberry.natives.desktop.dragout;

import org.jspecify.annotations.NullMarked;
