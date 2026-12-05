/// The Vulkan loader, instance and device function tables.
///
/// The `layout` and `calls` packages hold values and bindings generated from
/// the Vulkan headers by `tooling/tools/natives/generate_vulkan.py`.
///
/// Vulkan is the operating system's: the loader (`libvulkan.so.1`,
/// `vulkan-1.dll`) is found at run time, and nothing is linked or shipped.
/// Two modules make a device of their own with it: `:optional:media`, which decodes
/// video on one, and `:optional:gpu`, which traces rays on one. Exported to those two
/// alone.
///
/// Read more: [Bringing a codec](https://goldberry.dev/docs/components/media.html#bringing-a-codec).
@NullMarked
package dev.goldberry.natives.vulkan;

import org.jspecify.annotations.NullMarked;
