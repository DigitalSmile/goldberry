package dev.goldberry.natives.sdl.gpu;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.sdl.calls.SdlPropertiesCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuBufferCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuDeviceCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuPipelineCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuResourceCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuSwapchainCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuCommandCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuComputeCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuDebugCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuRenderPassCalls;

/// The holder records this package calls through, bound once, the first
/// time anything here is used: the lazy holder idiom every binding class uses.
///
/// @param device     device creation and queries
/// @param resources  textures and transfer buffers
/// @param commands   command buffers, passes, blits and fences
/// @param swapchain  claimed windows and their swapchains
/// @param pipelines  shaders, samplers and graphics pipelines
/// @param renderPass what a render pass records
/// @param buffers    vertex and index buffers, their copies, and indexed draws
/// @param compute    compute passes and mip generation
/// @param debug      debug groups and labels
/// @param properties the property groups a device is configured with
record GpuCalls(
        SdlGpuDeviceCalls device,
        SdlGpuResourceCalls resources,
        SdlGpuCommandCalls commands,
        SdlGpuSwapchainCalls swapchain,
        SdlGpuPipelineCalls pipelines,
        SdlGpuRenderPassCalls renderPass,
        SdlGpuBufferCalls buffers,
        SdlGpuComputeCalls compute,
        SdlGpuDebugCalls debug,
        SdlPropertiesCalls properties) {

    /// The bound calls.
    static GpuCalls get() {
        return Holder.CALLS;
    }

    private static final class Holder {
        private static final GpuCalls CALLS = bind();

        private static GpuCalls bind() {
            var lookup = NativeLibrary.get().lookup();
            return new GpuCalls(
                    SdlGpuDeviceCalls.bind(lookup),
                    SdlGpuResourceCalls.bind(lookup),
                    SdlGpuCommandCalls.bind(lookup),
                    SdlGpuSwapchainCalls.bind(lookup),
                    SdlGpuPipelineCalls.bind(lookup),
                    SdlGpuRenderPassCalls.bind(lookup),
                    SdlGpuBufferCalls.bind(lookup),
                    SdlGpuComputeCalls.bind(lookup),
                    SdlGpuDebugCalls.bind(lookup),
                    SdlPropertiesCalls.bind(lookup));
        }
    }
}
