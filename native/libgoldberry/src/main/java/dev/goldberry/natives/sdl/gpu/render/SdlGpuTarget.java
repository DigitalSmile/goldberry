package dev.goldberry.natives.sdl.gpu.render;

import dev.goldberry.natives.sdl.gpu.SdlGpuSwapchainTexture;
import dev.goldberry.natives.sdl.gpu.SdlGpuTexture;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureView;

/// What a render pass or a blit can draw into: a texture the device made, one
/// level of one layer of it, or the swapchain texture of a claimed window for
/// the current frame.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public sealed interface SdlGpuTarget permits SdlGpuTexture, SdlGpuTextureView, SdlGpuSwapchainTexture {

    /// The width in pixels.
    int width();

    /// The height in pixels.
    int height();
}
