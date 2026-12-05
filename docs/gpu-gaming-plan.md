# GPU follow-ups

The optional GPU module presents composited windows, orders GPU layers with
ordinary widgets and supports software and Vulkan ray tracing through
`RayTracer`. Window present mode, frame capping, render scale, FSR 1 and
`RasterTexture` are available. The guide describes the exported APIs.
[GPU guide](../book/src/components/gpu.md)

| Work | Evidence needed |
|------|-----------------|
| HDR output | Exercise a supported HDR10 or extended-linear swapchain on an HDR display. Keep toolkit UI at SDR reference white and verify that the scene can draw above it. Media's current path tone-maps HDR for SDR. [Media colour decision](../book/src/adr/0659-hdr-and-wide-gamut-video-is-tone-mapped-to-sdr.md) |
| Hardware ray tracing on Windows | Run `RayTracerTest` with `goldberry.raytracing.required`, `:optional:gpu:rayTraceProbe` and the ray-traced Showcase room on a Windows machine with a Vulkan ray-tracing GPU. [Ray-tracing guide](../book/src/components/gpu.md#ray-tracing) |
| Hardware ray tracing on macOS | Check which ray-tracing capabilities a real Metal device and MoltenVK expose. Use the existing lighting reference to validate any candidate tier. [Vulkan tier decision](../book/src/adr/0666-rays-are-traced-on-a-vulkan-device-of-the-toolkits-own.md) |
| In-place composition | Run a real composited window on Metal and Direct3D 12 and record the selected upload path. The upload benchmark and the runtime device probe measure memory and transfer costs. The window run also covers repeated damaged frames and fallback. [In-place composition](../book/src/components/gpu.md#a-composited-window-paints-in-place-too) |
| Desktop recovery | Check composited windows when they move between displays with different scales and refresh rates. Test recovery from a GPU switch or device loss and check the CPU fallback. [Presentation decision](../book/src/adr/0480-windows-present-through-the-gpu-by-default-and-on-the-cpu-where-it-cannot.md) |
| Showcase and media GPU coverage | The Linux and macOS workflows run the native and optional GPU test tasks. `:example:gpuTest` for the Showcase room and `:optional:media:gpuTest` for video parity have separate entry points. Run both against the target driver when checking presentation changes. [GPU tests](testing.md#1-test-kinds) |
