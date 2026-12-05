/// SDL3 GPU downcall holders for devices, resources, pipelines and swapchains.
/// The wrappers bind the unbound handles to the native library on first use.
///
/// The package is internal to the native module. Native image builds prelink the
/// handles here before a GPU device is opened at run time.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
@NullMarked
package dev.goldberry.natives.sdl.gpu.calls;

import org.jspecify.annotations.NullMarked;
