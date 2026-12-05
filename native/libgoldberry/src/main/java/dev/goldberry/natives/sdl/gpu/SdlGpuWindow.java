package dev.goldberry.natives.sdl.gpu;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.Optional;

import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlWindowHandle;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuSwapchainCalls;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuPresentMode;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuSwapchainComposition;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureFormat;

/// A window claimed by a [SdlGpuDevice]: it presents through a swapchain, and has
/// no window surface while it is claimed, which is what a composited window is.
///
/// Closing it gives the window back, and the window surface can be asked for
/// again. It is claimed and released on the window's own thread, as SDL
/// requires. A device that closes releases the windows it still holds.
///
/// Read more: [The GPU canvas](https://goldberry.dev/docs/components/gpu.html#what-the-module-does-to-a-window) and
/// [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public final class SdlGpuWindow extends SdlGpuResource {

    private final SdlWindowHandle window;
    private SdlGpuPresentMode presentMode = SdlGpuPresentMode.VSYNC;

    SdlGpuWindow(SdlGpuDevice device, MemorySegment pointer, SdlWindowHandle window) {
        super(device, pointer);
        this.window = window;
    }

    /// The window claimed.
    public SdlWindowHandle window() {
        return window;
    }

    /// The format of the swapchain's textures, or empty when it is one this
    /// package does not model.
    public Optional<SdlGpuTextureFormat> textureFormat() {
        var value = device().calls().swapchain().getGPUSwapchainTextureFormat().call(device().handle(), handle());
        for (var format : SdlGpuTextureFormat.values()) {
            if (format.value() == value) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }

    /// Whether this window can present in `mode`. [SdlGpuPresentMode#VSYNC]
    /// always can.
    public boolean supports(SdlGpuPresentMode mode) {
        return device().calls()
                .swapchain()
                .windowSupportsGPUPresentMode()
                .call(device().handle(), handle(), mode.value());
    }

    /// The mode it presents in now.
    public SdlGpuPresentMode presentMode() {
        return presentMode;
    }

    /// Presents in `mode` from the next frame, with SDR composition.
    ///
    /// @throws IllegalArgumentException when the window does not support it
    /// @throws SdlException             when SDL refuses
    public void setPresentMode(SdlGpuPresentMode mode) {
        if (!supports(mode)) {
            throw new IllegalArgumentException(window + " cannot present in " + mode);
        }
        var swapchain = device().calls().swapchain();
        if (!swapchain
                .setGPUSwapchainParameters()
                .call(device().handle(), handle(), SdlGpuSwapchainCalls.COMPOSITION_SDR, mode.value())) {
            throw new SdlException("SDL_SetGPUSwapchainParameters", Sdl.get().lastError());
        }
        presentMode = mode;
    }

    /// Whether the window's swapchain can present in `composition` on the
    /// display it is on now: always for [SdlGpuSwapchainComposition#SDR],
    /// and for HDR where the display, the driver and the desktop all have it.
    /// The answer may change when the window moves to another display.
    public boolean supports(SdlGpuSwapchainComposition composition) {
        Objects.requireNonNull(composition, "composition");
        return device().calls()
                .swapchain()
                .windowSupportsGPUSwapchainComposition()
                .call(device().handle(), handle(), composition.value());
    }

    /// The `SDL_Window*`, for the command buffer's acquire.
    MemorySegment pointer() {
        return handle();
    }

    @Override
    void release(MemorySegment device, MemorySegment handle) {
        device().calls().swapchain().releaseWindowFromGPUDevice().call(device, handle);
    }

    @Override
    public String toString() {
        return "SdlGpuWindow[" + window + "]";
    }
}
