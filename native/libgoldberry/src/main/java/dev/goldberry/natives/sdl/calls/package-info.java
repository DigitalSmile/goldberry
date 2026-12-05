/// SDL3 downcall holders for subsystem lifecycle, properties, events and logging.
///
/// **Not exported**, like every `…calls` package. The callers are the wrappers in
/// `…natives.sdl` and its subpackages. Desktop, GPU, media and window bindings
/// live with their corresponding wrappers.
///
/// Marked for NullAway, so a parameter that may be null says so on its signature.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@NullMarked
package dev.goldberry.natives.sdl.calls;

import org.jspecify.annotations.NullMarked;
