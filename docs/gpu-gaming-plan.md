# GPU for games: ray tracing and the settings around it — implementation plan

Written 2026-10-25, before any code. `:gpu` draws a `canvas3d` well enough for
a lit cube; this plan covers what a game asks of it after that. That means ray
tracing first, and then the settings a game's options screen has: present mode
and frame cap, render scale and upscaling, anti-aliasing, anisotropy and HDR
output. It follows `gpu-plan.md`'s shape: what was found, the decisions with a
status, phases with exit criteria, risks, and a log.

Each decision becomes an ADR when it is taken, parked in `docs/snapshot/adr/`.
**D3 was taken on 2026-10-25: option (b), a Vulkan device of the toolkit's own
(ADR-0666), and with it D1 changed to ray-tracing pipelines.** The hardware
tier (phase 4) is built and tested, with scene updates, compaction and a
packed shadow mask (ADR-0667), and its CI lane runs on the x64 leg (lavapipe
at 128-bit vectors is refused, ADR-0668). **Phase 1 is done** (ADR-0669):
native ABI 26 binds the SDL_GPU calls a game needs, and `:gpu` has indirect
draws, a stencil test, constant blending and GPU-to-GPU copies. **Phase 2 is
done** (ADR-0670): a window's present mode and frame cap change at run time,
the `hud` shows them, and `GpuDevice.features()` answers what a device can do.
**Phase 5 is done** (ADR-0671): `canvas3d` draws at a render scale and
upscales bilinearly or with FSR 1, through `dev.goldberry.gpu.upscale`.
**Phase 7 is done** (ADR-0672, ADR-0673): the ray tracer traces a pixel's
lighting, occlusion and reflection included, and the showcase's GPU screen has
a ray-traced room with a game's graphics settings. **Phase 3 is done**
(ADR-0674): rays are traced in software behind the same `RayTracer`, on the
window's device, a BVH built in Java and walked by compute shaders, and a
frame's lighting is traced into textures; D2 was decided as a backend behind
the ray tracer, not an include. Open: phase 6 (HDR, waiting for a display) and
phase 8 (hardware ray tracing on Windows and macOS). The next free ADR number
is 0675.

## 1. Where things stand

Read from the tree and the machine on 2026-10-25.

| Area | State |
|------|-------|
| `:gpu`'s API | Devices, textures (2D, arrays, cubes, 3D, mips, float formats, sampled depth, MSAA with resolve), buffers, anisotropic and comparison samplers, graphics and compute pipelines, storage textures and buffers, scoped copy, render and compute passes, readback. `canvas3d` drives an application's `Canvas3dRenderer` |
| SDL | 3.4.18, static in `libgoldberry`. 73 `SDL_GPU` functions exported. **26 are not**, and some of them are what games use: `SDL_DrawGPU[Indexed]PrimitivesIndirect`, `SDL_DispatchGPUComputeIndirect`, `SDL_SetGPUStencilReference`, `SDL_SetGPUBlendConstants`, `SDL_CopyGPUTextureToTexture`, `SDL_CopyGPUBufferToBuffer`, `SDL_BindGPUComputeSamplers`, `SDL_BindGPUVertexStorageTextures`, `SDL_WindowSupportsGPUSwapchainComposition`, `SDL_WaitForGPUIdle`, `SDL_SetGPU{Texture,Buffer}Name`, `SDL_GetGPUDeviceProperties`. **All fourteen named here are exported since ABI 26** (phase 1, ADR-0669), with `SDL_GetStringProperty` to read the adapter's name |
| Ray tracing in SDL_GPU | **None.** SDL_GPU has no acceleration structures, ray queries or ray-tracing pipelines, and no mesh shaders, shading rate or timestamp queries either. Its FAQ (`SDL_gpu.h`) says these are "not in the 'never' category" but "definitely not 'near future' items" |
| Native handles | **SDL hands out none**: no `VkDevice`, `ID3D12Device` or `MTLDevice`, no `VkImage` behind a texture, and no command buffer to record into. `SDL_GetGPUDeviceProperties` gives names and versions alone |
| Ray tracing outside SDL | Researched 2026-10-25 (§7). No API that this project can call traces rays on all three platforms. SDL declined a ray-tracing API (libsdl-org/SDL#11147, not planned) and has not decided on native handles (#10876, open, 3.x). wgpu has ray queries on Vulkan, DX12 and Metal, but behind an experimental flag, with no ray-tracing pipelines, and only in Rust: wgpu-native 29.0.1.1's C header has none. MoltenVK's ray tracing is an open, opt-in pull request (KhronosGroup/MoltenVK#2771); KosmicKrisp (Mesa 26, Vulkan 1.4 on Metal) has none. Diligent's Metal backend is commercial; The Forge is a whole framework with its own shader language. Slang compiles one ray-query shader to SPIR-V, DXIL and Metal |
| `SDL_GPUVulkanOptions` (3.4) | `SDL_PROP_GPU_DEVICE_CREATE_VULKAN_OPTIONS_POINTER` takes an API version, a feature chain and extra device and instance extensions. So SDL's own `VkDevice` **can be created with the ray-tracing extensions on**, but nothing outside SDL can then reach it |
| Vulkan in Java already | `:media`'s `platform.vulkan.ffm`: bindings generated from the system's Vulkan 1.4.341 headers by `tools/media/generate_vulkan.py`, the system loader opened at run time, its own `VkDevice` for Vulkan Video, and pictures copied back. Unexported and `:media`'s alone. **Moved on 2026-10-25** to `:natives`' `dev.goldberry.natives.vulkan` (holders in `…vulkan.calls`), exported to `:media` and `:gpu`, generated by `tools/natives/generate_vulkan.py` (ADR-0666) |
| Shaders | HLSL compiled offline by DXC into SPIR-V and DXIL (shader model 6.0, as `ShaderFormat` says), and to MSL by SPIRV-Cross. Committed with their sources' hashes (`ShaderManifestTest`) |
| Present | VSYNC by default. `goldberry.backend.vsync=false` gives MAILBOX or IMMEDIATE, **at launch only**. Two frames in flight; `FramePacer` stays on. No frame cap, and no runtime switch |
| CI | The GPU lane runs lavapipe on `ubuntu-24.04` and `-arm`. Whether that Mesa has lavapipe's ray tracing is not known (§4, phase 0) |

The ray-tracing extensions on the two Vulkan devices here, probed on
2026-10-25 with a ctypes script against `libvulkan.so.1`:

| Extension | GTX 1660 Ti (NVIDIA 610.57) | lavapipe (Mesa 26.0.8, LLVM 21) |
|-----------|-----------------------------|----------------------------------|
| `VK_KHR_acceleration_structure` | yes | yes |
| `VK_KHR_ray_query` | **no** | yes |
| `VK_KHR_ray_tracing_pipeline` | yes | yes |
| `VK_KHR_ray_tracing_position_fetch` | no | yes |
| `VK_KHR_buffer_device_address` | yes | yes |
| `VK_EXT_mesh_shader` | yes | yes |
| `VK_KHR_fragment_shading_rate` | yes | no |

The 1660 Ti has no RT cores; NVIDIA runs its ray-tracing pipelines on the
shader cores and does not offer ray queries on it. **This machine's GPU cannot
test inline ray queries in hardware, and lavapipe can.**

## 2. What this plan delivers

1. **What a device can do, asked for, never assumed.** `GpuDevice.features()`
   answers with a `GpuFeatures` record: ray tracing (none, software, hardware),
   indirect draws, sample counts, anisotropy, HDR output. Anything a game turns
   on is checked against it first.
2. **The SDL_GPU features that are bound nowhere yet**: indirect draws and
   dispatches, stencil reference, blend constants, texture and buffer copies,
   compute samplers and vertex storage textures.
3. **Ray tracing everywhere, in software.** A two-level bounding volume
   hierarchy (BVH) built in Java and walked by the toolkit's compute shaders,
   behind the same `RayTracer` as the hardware tier (D2, ADR-0674). It runs on
   every SDL_GPU driver (Metal, D3D12, Vulkan, lavapipe) through the compute
   passes that exist today.
4. **Ray tracing in hardware, on Vulkan**, on a device of the toolkit's own
   (D3, ADR-0666), behind the same `RayTracer`.
5. **Game settings**: present mode and frame cap changed at run time, a
   `canvas3d` render scale with an upscaler (bilinear, or AMD FSR 1's EASU and
   RCAS, built as fragment passes), and an optional HDR10 swapchain.
6. **A showcase chapter** with a ray-traced scene (shadows, reflections, ambient
   occlusion) and a settings panel that switches all of it live.

**Not in this plan**, so it is not rediscovered:

- ray-tracing *pipelines* (raygen, hit and miss shaders, shader binding tables); D1 says why;
- mesh shaders and variable-rate shading: SDL_GPU has neither, and the two devices here disagree on which they have;
- GPU timestamp queries: SDL has none, so frame times stay CPU-side, as the `hud` measures them today;
- DLSS, XeSS and FSR 2/3: proprietary SDKs, or temporal upscalers that need motion vectors from the renderer;
- a game engine: scene graphs, materials and asset loading stay the application's. The toolkit gives the queries and the settings.

## 3. Decisions

Marked **proposed** until phase 0 or the user takes them.

### D1. Rays are traced by inline ray queries from compute shaders (proposed; changed by D3)

**Changed with D3 (ADR-0666):** on a device of the toolkit's own, the hardware
tier uses **ray-tracing pipelines** (`trace.lib.hlsl`: ray generation, two
misses, one closest-hit group). The argument below was that ray queries fit
SDL's compute passes; on our own device nothing has to, and pipelines run on
the GTX 1660 Ti, which has no ray queries. The software tier (D2) still means
compute shaders on SDL's device, and keeps its include.

There are two ways to trace rays:

- **Ray queries**: `RayQuery` in HLSL (DXR 1.1), `VK_KHR_ray_query`, Metal's `intersector`. Called from any shader, in compute in practice.
- **Ray-tracing pipelines**: separate raygen, hit and miss shaders with a binding table.

Ray queries go into the compute passes `:gpu` already has, they are the one
model all three APIs share, and they cover what a game uses rays for: shadows,
reflections, ambient occlusion and picking. A pipeline would need a fourth kind
of pipeline, a binding table and a dispatch SDL_GPU does not have.

The cost is this machine: the 1660 Ti has pipelines and no ray queries, so it
runs the software tier (D2). It has no RT cores either, so its pipelines run on
the shader cores, as the software tier does. Phase 0 measures how far apart
the two are on it.

### D2. Software first: a BVH built in Java, traversed in HLSL (decided 2026-10-25: a backend behind `RayTracer`, ADR-0674)

**Decided by the user on 2026-10-25, as option (a)** of the two that D3's
change left: the software tier is a second backend behind `RayTracer`, opened
on the window's device, with the same `Hits`, `ShadowMask` and `Lighting`, and
`traceLighting` into textures in a frame. The include was option (b); with the
hardware tier a Java API on another device, it could not have switched to
hardware rays. Of the bullets below, the two levels, the binned heuristic and
the Java walk were built as written; the BLAS is never refitted, because a
mesh whose triangles change is a new scene in both tiers; there are five
buffers, not three; and there is no `bindAccelerationStructure` or shipped
include. ADR-0674 has the details.

- **Bottom level (BLAS)**: one per mesh, built once from its triangles with a binned surface-area heuristic, and refitted (bounds only) when a skinned mesh moves.
- **Top level (TLAS)**: over instances (mesh and 3×4 transform, mask, id), rebuilt every frame on the CPU; its cost for a few thousand instances is in phase 0's benchmark.
- **On the GPU**: three storage buffers (nodes, triangles, instances), bound by `ComputePass.bindAccelerationStructure`, and traversed by `goldberry/raytrace.hlsli`: `gb::traceClosest`, `gb::traceAny` (for shadows), and a hit record with instance id, primitive id, barycentrics and distance.
- **The include is the API.** It reads the same with the hardware tier (D3): `GB_RAYTRACE_HARDWARE` switches its body to `RayQuery<…>`, so an application writes one shader and compiles it twice.
- **Tested exactly**: a Java traversal of the same BVH is the reference, and the GPU's hit ids and primitive ids must match it ray for ray, as the Y'CbCr shaders match `YuvConversion` (ADR-0477).

### D3. How the hardware tier reaches the device (decided 2026-10-25: (b), ADR-0666)

The user chose **(b)**, keeping the FFmpeg work's "no SDL patch" rule. The
analysis that led there is kept below.

Three ways, and each costs something:

| | (a) A small SDL patch | (b) A second Vulkan device | (c) Wait for upstream |
|-|-----------------------|----------------------------|-----------------------|
| What | `SDL_GPUVulkanOptions` turns on `rayQuery`, `accelerationStructure` and `bufferDeviceAddress`. The patch adds read-only properties for the `VkInstance`, `VkPhysicalDevice`, `VkDevice`, queue and family, and a texture's or buffer's `VkImage`/`VkBuffer`. Acceleration structures are built on our own command buffers on SDL's queue, on the device's one thread. The shader gets each structure's device address in a uniform and turns it into a handle with `OpConvertUToAccelerationStructureKHR`, so SDL's descriptor layout does not change | `:media`'s generated bindings moved to `:natives` as `natives.vulkan` (exported to `:media` and `:gpu`), plus a device of our own that traces into its own image, which is copied back through host memory into an SDL texture | Nothing until SDL_GPU has ray tracing |
| Cost | A patch rebased on every SDL bump (phase 6b's precedent, and its risk row). Keeping in step with SDL's image layouts | Two copies through the host every frame (about 8 MB each way at 1080p), two devices' memory, and a frame of latency | No hardware ray tracing |
| Platforms | Vulkan (Linux, Windows). D3D12 and Metal would need the same patch for their own devices | Wherever the system has Vulkan ray tracing, whatever driver SDL presents with: Linux, and Windows under D3D12 too. Metal through MoltenVK once it has ray tracing (phase 8) | – |

**Recommended: (a)**, once phase 0's spike shows SDL still creates its device
with the features on, and that a structure built outside SDL is read by an
SDL-made compute pipeline on lavapipe. Against it: the FFmpeg phase-4 work
chose "no SDL patch" (staged planes instead), and this would be the first patch
applied to SDL. If the user keeps that rule, (b) is the fallback: hardware rays
behind a copy-back, worth it only where tracing costs more than the copies,
which phase 0 measures. Either way D3D12 and Metal stay on the software tier
until there is a patch or upstream support.

**Corrected 2026-10-25.** The last sentence held for (a), not for (b). The
device (b) made is the toolkit's own and does not care which driver SDL
presents with, and `VulkanLoader` opens `vulkan-1.dll`: a Windows machine whose
driver has the Vulkan ray-tracing extensions (NVIDIA GTX 16 and RTX, AMD RX
6000 on, Intel Arc) traces in hardware today while SDL draws with D3D12. Not
yet run there. macOS has no Vulkan of its own; the same tier reaches Metal
when MoltenVK ships ray tracing, and a Metal backend of the toolkit's own is
the fallback if it does not (phase 8).

### D4. Ray tracing is a capability with three answers (built: ADR-0666, ADR-0674)

**Built with phase 4 (ADR-0666)** as two answers, `Unavailable(reason)` and
`Hardware(device)`, and **completed with phase 3 (ADR-0674)**: `Software(device)`
joined, `Hardware` and `Software` are `RayTracing.Available`, and the mode has
`SOFTWARE`. `RayTracer.availability(device, mode)` answers what
`open(device, mode)` would open; `AUTO` is the hardware tier where its device
is a GPU and the software tier otherwise. **Changed with phase 2 (ADR-0670):**
`GpuDevice.features()` does not carry it. `RayTracer.availability()` stays the
one answer, because it opens a Vulkan device on first ask and its package
already depends on `dev.goldberry.gpu`.

```java
public sealed interface RayTracing permits RayTracing.None, RayTracing.Software, RayTracing.Hardware {
    record None(String reason) implements RayTracing {}
    record Software() implements RayTracing {}
    record Hardware(String api, boolean positionFetch) implements RayTracing {}
}
```

`GpuDevice.features().rayTracing()` answers. An application asks with a
`RayTracingMode` (`OFF`, `AUTO`, `SOFTWARE`, `HARDWARE`), and
`AccelerationStructure.build(device, scene, mode)` refuses `HARDWARE` where the
device answers otherwise, naming the reason, as `createShader` names a missing
format. `goldberry.gpu.raytracing=off|software|auto` overrides it, as
`goldberry.gpu` does for the GPU itself.

### D5. Settings are the renderer's, present mode is the window's (proposed)

- **The window's**: present mode (`VSYNC`, `MAILBOX`, `IMMEDIATE`) and a frame cap, both changed at run time through `SDL_SetGPUSwapchainParameters` and `FramePacer`, and HDR output (D6). These are the `PresentMode` enum `gpu-plan.md` deferred to "its consumer", which a settings screen is. Where the window presents on the CPU, the setting is kept and does nothing, and the window says so.
- **The canvas's**: `canvas3d render-scale=0.5..2 upscale=linear|fsr1`. The renderer draws into a target of the scaled size, and the layer upscales it into the box before the composite.
- **The renderer's**: MSAA, anisotropy, ray-tracing mode, shadow resolution. A `GraphicsSettings` record with withers is a convenience the showcase uses; the toolkit does not apply it, because only the renderer knows its passes.

### D6. HDR output is an option, not the default (to measure)

`SDL_WindowSupportsGPUSwapchainComposition` and the `HDR10_ST2084` and
`HDR_EXTENDED_LINEAR` compositions exist in SDL 3.4. The UI texture is SDR
BGRA, so a window in HDR draws its UI at SDR white (203 nits for PQ, BT.2408)
and a canvas's scene above it. `ToneMapping` already has PQ and the gamuts.
Phase 6 measures it on a display that has HDR. Without one it stays out.

## 4. Phases

### Phase 0 — spikes and measurements

| Item | Question | Status |
|------|----------|--------|
| Lavapipe on the runners | Which ray-tracing extensions does `ubuntu-24.04`'s and `-arm`'s Mesa expose? The lane already installs `vulkan-tools`, so print `vulkaninfo --summary` and the extensions | **answered** (Snapshot 76, 2026-10-25): both legs' lavapipe (Mesa 25.2.8) lists `VK_KHR_acceleration_structure`, `VK_KHR_ray_tracing_pipeline`, `VK_KHR_ray_query`, `VK_KHR_deferred_host_operations` and `VK_KHR_buffer_device_address`. The x64 leg passed every ray-tracing test, required. **The arm64 leg crashed the JVM** building a scene: lavapipe at 128-bit vectors, which every arm64 machine runs, as [aether#2562](https://github.com/aether-lang-dev/aether/issues/2562) found; reproduced here on x86 with Mesa 26.0.8 under `LP_NATIVE_VECTOR_WIDTH=128`. Refused since ADR-0668 |
| Shader toolchain | Does DXC compile `RayQuery` (SM 6.5) to SPIR-V (`SPV_KHR_ray_query`) and to DXIL, and does SPIRV-Cross take the SPIR-V to MSL `intersector`? The software include through all three is the first must | **not needed** (2026-10-25): D1 changed and the software tier is plain compute (`cs_6_0`), which DXC compiles to SPIR-V and DXIL and SPIRV-Cross to MSL, as every built-in shader is (ADR-0674) |
| SDL with RT features on | `SDL_GPUVulkanOptions` with Vulkan 1.2, `rayQuery`, `accelerationStructure` and `bufferDeviceAddress` on lavapipe and the 1660 Ti (where ray queries are refused, so the device must be made without them): does SDL still create its device, and does every GPU test still pass? | **not needed**: D3 is (b), which leaves SDL's device as it is |
| D3 (a) | The patch's size, then one acceleration structure built outside SDL and read by an SDL compute pipeline on lavapipe, checked against the Java reference | **not needed**: D3 is (b) |
| D3 (b) | Copying a 1080p and a 4K image back through the host between two devices: CPU and GPU time | **measured in effect** (ADR-0674): the probe's 1080p lighting into textures, which the hardware tier traces, copies back and uploads, took 58 ms on the 1660 Ti against the software tier's 53 ms on the same GPU with no copy |
| Software traversal cost | 1080p, one shadow ray a pixel, against a 100k-triangle scene: lavapipe, the 1660 Ti, and Metal if a Mac is at hand. Recorded in a benchmark (`src/benchmark`), with no bound in a test (ADR-0560) | **done** (2026-10-25, `:optional:gpu:rayTraceProbe`, 132,450 triangles): the 1080p shadow mask is 14 ms on the 1660 Ti and 660 ms on lavapipe, against the hardware tier's 7 and 605 ms; 4K 41 ms and 2.1 s. Metal waits for a Mac |

**Exit:** D1, D2 and D4 recorded as ADRs; D3 decided by the user with the
numbers in front of them.

### Phase 1 — the SDL_GPU functions not bound yet

| Item | Status |
|------|--------|
| Exports and holders for the indirect draws and dispatch, stencil reference, blend constants, texture and buffer copies, compute samplers, vertex storage textures, `WaitForGPUIdle`, resource names, `GetGPUDeviceProperties`, `WindowSupportsGPUSwapchainComposition`. Struct layouts (`SDL_GPUIndirectDrawCommand`, `…IndexedIndirectDrawCommand`, `…IndirectDispatchCommand`, `…TextureLocation`, `…BufferLocation`) in the shim's table and `LayoutVerifier`. Native ABI bumped | done (ADR-0669): ABI 26, fifteen exports with `SDL_GetStringProperty`, the five structs and the stencil-op, composition, indirect-usage, depth-stencil-format and constant-blend constants probed; holders in the existing `…calls` records; `SDL_FColor` by value written out in its holder |
| `:gpu`: `RenderPass.drawIndirect/drawIndexedIndirect`, `ComputePass.dispatchIndirect`, `RenderPass.setStencilReference`, `setBlendConstants`, `CopyPass.copy(texture→texture)` and `copy(buffer→buffer)`, `BufferUsage.INDIRECT` already mapped. Misuse refused in Java, as everywhere in the API | done (ADR-0669). `BufferUsage.INDIRECT` was **not** mapped (nor `SdlGpuBufferUsage`'s bit); added. The stencil reference and blend constants had nothing to read them, so a `StencilTest`/`StencilOp` on `PipelineSpec`, `D24_UNORM_S8_UINT`/`D32_FLOAT_S8_UINT`, `DepthTest.off`, `DepthTarget.clearStencil` and `BlendMode.CONSTANT` came with them. Also: `ComputePass.bindSamplers`, `RenderPass.bindVertexStorageTextures`, `GpuDevice.adapter()`/`waitForIdle()`, `setDebugName`; the command records in the new exported `dev.goldberry.gpu.indirect`; `SdlGpuWindow.supports(composition)` kept in `:natives` for phase 6 |
| Tests: each call against a Java reference through readback, on the GPU lane; argument checks in the ordinary task | done: `GpuGameFeaturesTest` (15, three new test shaders `command.comp`, `sampled.comp`, `displaced.vert`), `SdlGpuDeviceTest` (copies, adapter, names, compositions), `IndirectCommandTest`, value and spec tests. Green on lavapipe (`:natives:gpuTest` 44, `:optional:gpu:gpuTest` 116) and on the GTX 1660 Ti under x11 (45, 116). Found by the first run: SDL **aborts** on a texture both sampled and storage-read by a draw, so `TextureSpec` and `createTexture` refuse it now |

**Exit:** `:natives:check` and `:optional:gpu:check` green here and on lavapipe;
`ExportListTest` holds the new list. **Met 2026-10-25**; CI ran it in Snapshot 78, which found Metal's missing `D24_UNORM_S8_UINT` (§7).

### Phase 2 — features and present settings

| Item | Status |
|------|--------|
| `GpuFeatures` record from the device: driver, adapter name (`GetGPUDeviceProperties`), sample counts, anisotropy, indirect first instance, HDR compositions, `RayTracing` (D4) | done (ADR-0670), as `GpuDevice.features()`, asked once and kept: driver, adapter, shader formats, colour and depth sample counts (**not contiguous**: lavapipe has 1, 4, 8), stencil formats, compressed formats, float targets. Left out: anisotropy and indirect first instance, which SDL does not report; HDR compositions, which are a window's (`SdlGpuWindow.supports`, phase 6); `RayTracing`, which stays `RayTracer.availability()` (D4 changed) |
| `PresentMode` and a frame cap on `Window`, changed at run time; `goldberry.backend.vsync` stays as the launch default | done (ADR-0670): `dev.goldberry.render.window.PresentMode` with fallbacks; `Window.presentMode(mode)`/`presentMode()` and `frameCap(hertz)`/`frameCap()`; `Sdl3Window` applies the request at the claim and on each change, keeps it on the CPU; the compositor claims in VSYNC and no longer reads the property; `FrameCap` per window, and the loop holds a window in MAILBOX/IMMEDIATE by its cap alone (`FramePacer.isDue(now, cap, waits)`, `capWait` per window); capped frames are held, not late |
| `hud` readings for the present mode and the cap | done: `FrameStats.presentMode()`, `frameCap()`, `budgetHertz()`; the `pacing` reading (`pacing mailbox, cap 144`); every budget a share of `budgetHertz()` |

### Phase 3 — software ray tracing (ADR-0674)

Built on 2026-10-25, once D2 was decided as a backend behind `RayTracer`. New
packages, none exported: `dev.goldberry.gpu.raytrace.bvh` (the builder, the
two levels' layouts, the Java walk), `…raytrace.compute` (the software tier)
and `…raytrace.tier` (what both tiers share). In the exported
`dev.goldberry.gpu.raytrace`: `LightingTargets`, `RayTracing.Available` and
`Software`, `RayTracingMode.SOFTWARE`, `RayTracer.open(device, mode)`,
`availability(device, mode)` and `traceLighting(frame, …)`. In `dev.goldberry.gpu`:
`GpuFrame.readback(GpuBuffer, offset, size)` and `BufferReadback`.

| Item | Status |
|------|--------|
| `BvhBuilder`: binned SAH over triangles, a flattened depth-first node array (32 bytes a node), leaves of up to four triangles; refit for moved vertices | done: 16 bins along the centroids' widest axis, a leaf where splitting costs more, a median split where the bins cannot part the centroids, a forced leaf at depth 48 (the shaders' stacks), boxes widened by 4 units in the last place. **No refit**: a mesh whose triangles change is a new scene in both tiers, so nothing would call it |
| TLAS over instances, rebuilt per frame; instance mask and id; non-uniform scale and mirroring handled by the inverse transform | done (`InstanceLevel`): leaves of up to two instances, each with its world-to-object rows (inverted in double precision), mesh root, first normal, 24-bit id and 8-bit mask; an instance that flattens its mesh has no inverse and is left out. An update rebuilds it in Java, 0.5 ms for 201 instances |
| `AccelerationStructure` as a `GpuResource`: its three storage buffers, uploaded through the existing staging; `ComputePass.bindAccelerationStructure(firstSlot, structure)` | **changed**: `ComputeScene`, behind `RayScene`, holds five storage buffers (the top level's nodes, the instances, the meshes' nodes, the triangles, the face normals); nothing is bound by an application, since the toolkit's shaders are the only ones that walk it |
| `goldberry/raytrace.hlsli` shipped in the jar, and an include path for `:optional:gpu:compileShaders` and for applications' shaders | **changed**: `raytrace.hlsli` is a built-in include of `trace.comp` (records or lighting into a buffer), `shadows.comp` (the mask a word a thread) and `lighting.comp` (the lighting into two textures), named in `BuiltInComputeShader`. Not offered to applications; it could be later, on the same BVH |
| Reference traversal in Java; the GPU's hits match it ray for ray (ids exact, distance within 1e-4) on lavapipe and here | done: `BvhTraversal` walks the packed buffers as the shaders do, and `SoftwareSceneTest` holds it to the double-precision `ReferenceTracer` over 9,000 rays (cubes on the ground, a crowd of 60 turned, scaled and mirrored instances, shadow rays, axis-aligned rays). On the GPU, `RayTracerContract`'s 15 tests run on each tier (`HardwareRayTracerTest` in `:optional:gpu:test`, `SoftwareRayTracerTest` in `gpuTest`), green on lavapipe and the 1660 Ti, and the lighting traced into textures equals the lighting returned, byte for byte, in both tiers |
| Unit tests for the builder: SAH cost, every triangle in exactly one leaf, bounds containing their children, refit equal to a rebuild's bounds | done (`BvhBuilderTest`, `LevelsTest`): every primitive in one leaf, boxes around children and primitives, the layout depth first, two clusters split at the root, a tree cheaper than a leaf, a median split, the depth bound on input made to be deep, the refusals; the layouts word for word, the widening, the inverse transforms, the flattened and foreign instances |
| The showcase's room in software, and the panel's Software segment | done: `RoomRenderer` opens `RayTracer.open(device, mode)` and traces into `LightingTargets` in the frame in either tier; the panel offers Off, Software and Hardware, a refusal kept per tier. `RoomRendererTest.software` holds the software tier on lavapipe to the hardware tier's `gpu-room-traced` golden at the room's tolerance, and passes |
| The benchmark | done: `:optional:gpu:rayTraceProbe` measures each tier there is, the software tier on the window's device always, and a frame's lighting into textures. Numbers in ADR-0674 and the phase 0 row |

**Exit:** a 1080p shadow pass over phase 0's 100k-triangle test scene matches its
reference on lavapipe and the 1660 Ti; the benchmark recorded. **Met 2026-10-25**:
the contract's shadow and lighting tests match the references on both, and the
probe's 132,450-triangle scene is measured on both. Metal and Direct3D 12 run
the same shaders, untested until CI's macOS and Windows lanes run them (they
have no device for the parity tests, which skip there).

### Phase 4 — hardware ray tracing on a Vulkan device of the toolkit's own (D3 (b), ADR-0666)

Taken up first, on 2026-10-25, once D3 was decided.

| Item | Status |
|------|--------|
| `natives.vulkan`: `:media`'s bindings moved to `:natives` (exported to `:media` and `:gpu`), the holders in `…vulkan.calls` linked through `Downcalls` (so the foreign metadata records them, and the package is initialised at build time), device functions grouped core / video / ray tracing. The generator in `tools/natives/`, with the ray-tracing structs, constants and functions; its enum parser fixed (values beside `#ifdef` were dropped). `VulkanLayoutTest` (1633 probe lines), `VulkanHoldersTest`; `:media`'s Vulkan Video tests green on the 1660 Ti through the moved bindings | done |
| `RayDevice`: one a process, the device with the extensions, features (buffer device address, synchronization2, acceleration structures, pipelines) and a compute queue; a discrete GPU first, the CPU last; `goldberry.raytracing.device` picks by name; a refusal names each device and what it lacks | done |
| `AccelerationScene`: a BLAS a distinct mesh, all built in one call with scratch each, a barrier, the TLAS over `VkAccelerationStructureInstanceKHR`s (24-bit id, 8-bit mask, both faces); inputs freed after the build | done; compacted and updatable since ADR-0667 (the row below) |
| `RayPipeline` from `trace.lib.hlsl` (`:optional:gpu:compileRayShaders`, SPIR-V `lib_6_3`, its own task and manifest); shader binding table laid out by `ShaderBindingTable`; push constants by `RayConstants` | done |
| `dev.goldberry.gpu.raytrace` (exported): `TriangleMesh`, `Transform`, `Instance`, `SceneGeometry`, `Camera`, `Ray`, `TraceRequest`, `RayTracer`, `RayScene`, `Hits`, `Hit`, `RayTracing`, `RayTracingMode`; `goldberry.raytracing=off|auto|hardware` | done |
| Parity against a double-precision reference (every pixel off an edge: instance, triangle, distance, barycentrics, shadow) | done: `RayTracerTest`, 9 tests, green on the GTX 1660 Ti and on lavapipe (`-Pgoldberry.raytracing.device=llvmpipe`, 6.8 s); skipped without a device unless `goldberry.raytracing.required` |
| The hits into SDL's textures: `Hits.shadowMask()` (`R8_UNORM`), `distances()` (`R32_FLOAT`), `records()` (storage buffer) for `CopyPass.upload` | done as data; no `canvas3d` sample draws them yet (phase 7) |
| A device-local hits buffer, copied in one `vkCmdCopyBuffer` to a cached host buffer (`HOST_CACHED` preferred for readback) | done: the shaders writing 50 MB straight into host memory cost 99 ms of a 133 ms trace; now 15 ms GPU and copy, 14 ms into the Java heap |
| Output packed (a shadow mask traced as bytes on the GPU, not 24-byte records copied and reduced in Java), TLAS updates and BLAS compaction | done (ADR-0667): `RayTracer.traceShadows` → `ShadowMask` (a fill, then an `InterlockedOr` a lit pixel; `vkCmdFillBuffer` bound), 1080p 8–9 ms against 30–33 ms of records plus 4–6 ms in Java on the 1660 Ti; `RayScene.update` rebuilds the TLAS alone over the same meshes, 201 instances in about 1 ms; BLASes compacted through a size query, 11.9 → 9.6 MB on NVIDIA, no change on lavapipe. Not built: refitting a deforming mesh's BLAS |
| The GPU lane: `goldberry.raytracing.required` and the lavapipe device on `linux.yml`'s GPU job, once phase 0 says the runners' Mesa has the extensions | done (Snapshot 76 and after): a step after "GPU tests on lavapipe" in the verify job runs `:optional:gpu:test --tests 'dev.goldberry.gpu.raytrace.*'` on `llvmpipe`, required where `vulkaninfo` lists both `VK_KHR_acceleration_structure` and `VK_KHR_ray_tracing_pipeline` and the device runs at 256-bit vectors. That is the x64 leg; the arm64 leg leaves a notice and skips (ADR-0668). Crash logs (`hs_err_pid*.log`) go up with the GPU test summary |
| Measured: `:optional:gpu:rayTraceProbe`, a 132,450-triangle scene (a 256² height field and 200 cubes of one mesh), primary and shadow rays, records copied out | done (2026-10-25), medians: **GTX 1660 Ti** build 28 ms, 1080p 26 ms, 4K 96 ms; **lavapipe** build 300 ms, 1080p 600 ms, 4K 2.2 s; the shadow mask from the records 3.6 ms at 1080p, 13 ms at 4K. With ADR-0667 the probe adds the update, the compacted sizes and the packed mask; that ADR's table has the numbers, from a loaded machine |
| The ray tracer on the module path with native access for `dev.goldberry.natives` alone and `--illegal-native-access=deny`: mapping (`reinterpret`) moved into `natives.vulkan.VulkanMemory`; `NativeAccessTest` keeps restricted calls out of `:gpu` | done |

### Phase 5 — render scale and upscaling

| Item | Status |
|------|--------|
| `canvas3d render-scale=` and `upscale=`: the renderer's target at the scaled size, and the layer upscales into its box | done (ADR-0671): `RenderScale` (factor 0.5–2, `UpscaleFilter`, sharpness 0–1) on `Canvas3d` as a sixth component, the five-argument constructor kept; `render-scale=`, `upscale=`, `sharpness=` in markup. The layer draws into a colour and depth texture of its own at the scaled size and hands the result to an `Upscaler`; at 1 it draws into the target as before. A new scale changes the painter, so an on-demand canvas is drawn again, resized, not re-initialised. `Upscaler` is public in the new exported `dev.goldberry.gpu.upscale`, for a renderer's own textures |
| FSR 1 EASU and RCAS ported to HLSL compute (MIT, AMD; `THIRD-PARTY-NOTICES.md`), with a sharpness setting | done, as **fragment** shaders, not compute: the target is `B8G8R8A8_UNORM`, which SDL_GPU cannot write as storage everywhere, so compute would cost a copy a frame. `easu.frag`, `rcas.frag`, `fsr.hlsli`, checked against `ffx_fsr1.h` at `a21ffb8f`; RCAS's limiters keep their divisors off zero (AMD's 0×∞ NaN). Sharpness is RCAS's lobe scale, AMD's 0.2 stops (0.87) by default, 0 skips RCAS. A scale above 1, or FSR 1 bringing a picture down, is bilinear. Licence in `licenses/fidelityfx-fsr.txt`, `THIRD-PARTY-NOTICES.md`, `NOTICE` |
| Goldens at 0.5, 0.75 and 1.0 on lavapipe, with a tolerance written beside the test | done: `canvas3d-cube-fsr1-50`, `-fsr1-75`, `-linear-50` blessed on lavapipe beside the Metal-blessed 1.0; `Canvas3dGoldenTest.UPSCALED` (4 levels, 0.3% stray), the 1660 Ti 3 levels off. `UpscalerTest` (9) holds each pass to `Fsr1Reference`: exact on lavapipe, ≤1 a pass and ≤3 through EASU then RCAS on the 1660 Ti (RCAS's gain, 2.9 at the default). Not done: a mip-bias hint for the renderer |

### Phase 6 — HDR output (D6)

| Item | Status |
|------|--------|
| A window asks for `HDR10` or extended linear where `WindowSupportsGPUSwapchainComposition` says yes; the UI quad at SDR white; the canvas's scene above it | open |
| Measured on an HDR display, when one is at hand | open |

### Phase 7 — the showcase chapter

| Item | Status |
|------|--------|
| A scene with ray-traced shadows, reflections and ambient occlusion, its HLSL the showcase's own and checked by `ShowcaseShadersTest` | done (ADR-0672, ADR-0673). The hardware tier had primary and shadow rays only, so it gained a **lighting trace**: the scene keeps its face normals (bindings 2 and 3, read by the closest-hit shader through `WorldToObject3x4`), and `RayTracer.traceLighting` traces a shadow ray, cosine-weighted occlusion rays from a fixed hash sequence and a reflection ray from each hit, into `Lighting`'s `R8G8B8A8_UNORM` and `R32_FLOAT` planes; held to the double-precision reference (`LightingReference`) on the 1660 Ti and lavapipe. The room (`dev.goldberry.example.gpu.scene`: `RoomScene`, `Mesh`, `RoomRenderer`, `SceneSettings`; `room.vert`/`room.frag`) traces at the size the canvas draws at, uploads the two planes and reads a texel a pixel |
| A settings panel: ray tracing off/software/hardware (disabled with the device's reason), render scale and upscaler, MSAA, anisotropy, present mode and cap. All of it live | done (`RayTracedRoom`, a wide card on the GPU screen): ray tracing Off/Hardware, the effects' toggles, render scale (native and FSR 1's quality modes) and upscaler, anti-aliasing off/2×/4×/8×, anisotropy off/4×/16×, present mode, frame cap. **Changed:** everything shown by default is the same on every machine, for the goldens, so tracing starts off and `availability()` is asked when Hardware is chosen (disabled with the reason where unavailable), and MSAA and anisotropy are fixed counts the renderer fits to the device. Present mode and cap go to `host.window()`, kept where there is none. Software is offered since phase 3 (ADR-0674) |
| Goldens on lavapipe; the unavailable state on every lane; the guide section parked in `docs/snapshot/` until the release | done: `RoomRendererTest` (`gpu-room` on any driver at a tolerance of 3 levels, written beside it; `gpu-room-traced` on lavapipe; the refusal under `goldberry.raytracing=off`; 4× MSAA), `GpuChapterTest` (the unavailable reason and disabled segment with no device, every lane), `RoomSceneTest` (meshes, ids, and raster and traced cameras agreeing pixel for pixel). `gallery-gpu`, `gallery-gpu-drawn`, `shell-home`, the search index and `screen-forms-*.webp` retaken for the new card. **Open:** CI's GPU lane does not run `:example:gpuTest`, so these GPU goldens run locally. The lighting's guide paragraph is parked in `components-gpu.md` |

### Phase 8 — hardware ray tracing beyond Linux

Added 2026-10-25 from the research in §1. The `RayTracer` front stays one API
over every backend; each backend is held to the same double-precision
reference.

| Item | Status |
|------|--------|
| **Windows**: the Vulkan tier run by hand on a Windows machine with a ray-tracing GPU (`RayTracerTest` with `goldberry.raytracing.required`, `:optional:gpu:rayTraceProbe`, the showcase's room). Whether Mesa's lavapipe for Windows could give the Windows CI job a device is worth a look | open |
| **macOS, through MoltenVK**: when KhronosGroup/MoltenVK#2771 ships, `VulkanLoader` finds the Vulkan loader or MoltenVK on macOS, the instance enumerates portability drivers (`VK_KHR_portability_enumeration`) and the device enables `VK_KHR_portability_subset`. The pull request measured ray-tracing pipelines at about a quarter of ray queries' rate, so a ray-query tracer (compute, `RayQuery`) beside `trace.lib.hlsl` is part of it, where the device has `VK_KHR_ray_query` | waiting on MoltenVK |
| **macOS CI**: a probe of what the runners' paravirtual Metal device answers to `supportsRaytracing`, and what MoltenVK exposes there | open |
| **A Metal backend of the toolkit's own**, only if MoltenVK's ray tracing stalls: a Metal device through the Objective-C runtime (`natives.desktop.macos.ObjC` has the start of it), acceleration structures, and a ray-query kernel compiled to MSL (Slang reaches Metal's `intersection_query`). Its results copied into an SDL texture as Vulkan's are | not started |
| **DXR**: not planned. Windows GPUs that trace in D3D12 trace in Vulkan too, and `trace.lib.hlsl` would compile to DXIL `lib_6_3` if a machine is ever found that needs it | not planned |

## 5. Risks

| Risk | Mitigation |
|------|------------|
| The 1660 Ti cannot test hardware ray queries | Lavapipe can, and the GPU lane runs it. Parity tests compare the two tiers, so the software tier tested here vouches for the include |
| The runners' Mesa has no lavapipe ray tracing | Phase 0 finds out. If it has none, the hardware tier's tests are skipped there and required locally on lavapipe, as `goldberry.gpu.required` does for the device. **It has (Snapshot 76), but arm64's lavapipe crashes building a scene at its 128-bit vectors, so it is refused (ADR-0668) and the tests are required on x64 alone** |
| SDL changes its image layouts or queue use under a patched handle | Our command buffers only build acceleration structures, which are buffers; SDL images are never touched outside SDL. A test drives a build between two SDL submits |
| Software traversal too slow for 1080p on integrated GPUs | Render scale (phase 5) and a ray budget per pixel are the answer; the benchmark tells the guide what to promise. Measured on a GPU without ray-tracing cores (the 1660 Ti): a 1080p shadow mask in 14 ms and a 1080p frame's lighting in 53 ms. No integrated GPU measured yet |
| MSL ray queries through SPIRV-Cross are incomplete | Metal stays on the software tier, whose include is plain compute |
| MoltenVK's ray tracing does not ship, or ships slow | Metal has the software tier meanwhile; a Metal backend of the toolkit's own (phase 8) if it stalls |
| The BVH builder becomes a hot path for animated scenes | Refit instead of rebuild; TLAS only per frame; the builder's cost in the benchmark source set |

## 6. Documents kept in step

| Document | What changes | Status |
|----------|--------------|--------|
| `docs/TODO.md` | an entry pointing here | done (2026-10-25); D3 recorded |
| `docs/snapshot/adr/0666-…` | the D3 decision, with D1's change | done (2026-10-25) |
| `docs/snapshot/adr/0667-…` | scene updates, compaction, the packed shadow mask | done (2026-10-25) |
| `docs/snapshot/adr/0668-…` | lavapipe at 128-bit vectors refused | done (2026-10-25) |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) `## Ray tracing` | the guide section for `dev.goldberry.gpu.raytrace` | done (2026-10-25), parked; `update`, `structureBytes` and `traceShadows` added with ADR-0667 |
| `docs/snapshot/adr/0669-…` | phase 1: indirect draws, the stencil test, GPU copies | done (2026-10-25) |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) `## Indirect draws, stencil and copies` | the guide section for phase 1 | done (2026-10-25), parked |
| `docs/status.md` M4 | each phase as it closes | phases 1 to 5 and 7 written; 6 open |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) | settings, render scale; moved to the book at release | ray tracing, phases 1, 2 and 5 written |
| [`docs/snapshot/changelog-breaking-changes.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/changelog-breaking-changes.md) | `PipelineSpec`'s and `DepthTarget`'s new components, the new constants, the refused texture, ABI 26 | done (2026-10-25); phase 2's unpaced MAILBOX and the `pacing` reading added |
| `docs/snapshot/adr/0670-…` | phase 2: present mode and frame cap per window, `GpuFeatures` | done (2026-10-25) |
| [`docs/snapshot/guide-windows-present-mode.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/guide-windows-present-mode.md), `components-overlays-hud-pacing.md`, `components-gpu.md` `## What a device can do` | phase 2's guide pieces | done (2026-10-25), parked |
| `optional/gpu/src/main/java/module-info.java` | the new exported packages | done: `exports dev.goldberry.gpu.raytrace`, `exports dev.goldberry.gpu.upscale` |
| `THIRD-PARTY-NOTICES.md` | FSR 1 (MIT) | done (2026-10-25), with `licenses/fidelityfx-fsr.txt` and `NOTICE` |
| `docs/snapshot/adr/0671-…` | phase 5: render scale and FSR 1 | done (2026-10-25) |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) `## Render scale and upscaling` | phase 5's guide section and attribute rows | done (2026-10-25), parked |
| `docs/snapshot/adr/0672-…`, `0673-…` | phase 7: the lighting trace; the showcase's room and settings | done (2026-10-25) |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) `## Ray tracing`, **The lighting.** | `traceLighting` and `Lighting` | done (2026-10-25), parked |
| `docs/snapshot/adr/0674-…` | phase 3: the software tier behind the same ray tracer, D2 decided | done (2026-10-25) |
| [`docs/snapshot/components-gpu.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/components-gpu.md) `## Ray tracing` | the two tiers, asking first, the lighting into textures, what it costs, where it runs | done (2026-10-25), parked |
| [`docs/snapshot/changelog-breaking-changes.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/changelog-breaking-changes.md) | `RayTracer.device()`'s type, `RayTracingMode.SOFTWARE`, `open(SOFTWARE)` refused | done (2026-10-25) |
| `docs/gpu-plan.md` §2 "Not in M4" | HDR swapchains, compute in the public API: link here | open |

## 7. Log

| Date | Entry |
|------|-------|
| 2026-10-25 | Plan written. Found: SDL_GPU 3.4.18 has no ray tracing and hands out no native handles, but `SDL_GPUVulkanOptions` can turn the extensions on in its own device; 26 SDL_GPU functions are unbound, indirect draws among them. Probed: the GTX 1660 Ti has acceleration structures and ray-tracing pipelines and **no ray queries**; lavapipe (Mesa 26.0.8) has all three. Proposed: ray queries from compute (D1), software first (D2), and a choice between an SDL patch and a second device for the hardware tier (D3), left to the user |
| 2026-10-25 | **D3 decided by the user: (b)** (ADR-0666), and D1 changed to ray-tracing pipelines with it. Phase 4 built: `:media`'s Vulkan bindings moved to `:natives` (`natives.vulkan`, `…vulkan.calls`), grouped core / video / ray tracing, the generator in `tools/natives/` with its enum parser fixed; `dev.goldberry.gpu.raytrace` with `RayTracer` on its own device; `trace.lib.hlsl` compiled by the new `:gpu:compileRayShaders`. Green against a double-precision reference on the GTX 1660 Ti and on lavapipe. Open: packed output, TLAS updates, compaction, the CI lane, the measurements, and everything outside phase 4 |
| 2026-10-25 | Phase 4 measured (`:gpu:rayTraceProbe`) and its first cost found: the shaders wrote the 50 MB of 1080p records straight into host memory, 133 ms a trace on the 1660 Ti. A device-local buffer copied once into cached host memory brought it to 26 ms (4K: 535 → 96 ms); lavapipe is 600 ms at 1080p. The tracer runs on the module path with native access for `:natives` alone, its one restricted step (`vkMapMemory`'s `reinterpret`) moved to `natives.vulkan.VulkanMemory` |
| 2026-10-25 | Phase 4's packed output, TLAS updates and compaction built (ADR-0667). `RayTracer.traceShadows` returns a `ShadowMask` packed on the GPU. The first version traced four pixels per ray generation and wrote one word; it tied on the 1660 Ti and was 18% slower than the records on lavapipe, so the shader now zeroes the buffer with a fill (`vkCmdFillBuffer`, newly generated) and ORs a byte per lit pixel. `RayScene.update` rebuilds the TLAS alone, reusing its buffers; BLASes are compacted through a size query. 15 tests in `RayTracerTest`, green on the 1660 Ti and on lavapipe. No validation layer here, so the barriers were checked against the spec. Left in phase 4: the CI lane (phase 0) and BLAS refit for deforming meshes |
| 2026-10-25 | Phase 0's runner question, as far as it can be answered without a run: noble-updates has Mesa 25.2.8, and lavapipe has had ray tracing since 24.1, so both legs should have the extensions. The verify job got a "Ray tracing on lavapipe" step that prints them and requires the ray tracer's tests where both are listed (phase 4's lane row). Local `vulkaninfo` is not installed, so the step's extension check was tested against a fake; testing it that way caught a prefix match, now anchored with `\b`. The contributor guide's piece is parked as item 6 of [`docs/snapshot/contributing-testing-ci-matrix.md`](https://github.com/DigitalSmile/goldberry/blob/21a04a79ef29f322d3d005e66a1da3afc15e4cc8/docs/snapshot/contributing-testing-ci-matrix.md). Open: the run itself |
| 2026-10-25 | Snapshot 76 and Qodana 80, the first runs of the ray tracer. Phase 0's runner question is answered: both legs' lavapipe has the extensions, and x64 passes required. Three failures, all the ray tracer's. (1) `RayTracerTest` closed a tracer it never opened when it skipped, so the Java job, which has no device, failed all 15 skips; reproduced with `-Dgoldberry.raytracing.device=no-such-device`. (2) On arm64, lavapipe at 128-bit vectors crashes the JVM in its acceleration-structure build; reproduced on x86 with `LP_NATIVE_VECTOR_WIDTH=128` (Mesa 26.0.8), and no build flag or scratch size avoids it, so `RayDevice` refuses it (ADR-0668) and the CI step requires the tests on x64 alone. (3) Qodana: `DeviceBuffer` and `ShowcasePlayers` join the owned types in `profile.yaml`, the extension lookup is a set, the two log lines differ, and `Hits.height()` and `Ray.at()` are tested. Outside the plan, Windows failed `:example:prepareCatalogs` because two builds fetched one archive on a cold cache; `AssetCache` keeps the other build's archive when its own move is refused (`AssetCacheTest`) |
| 2026-10-25 | **Phase 1 built** (ADR-0669). Native ABI 26 exports the fourteen SDL_GPU calls §1 names plus `SDL_GetStringProperty`, probes their five structs, and binds them in the existing `…calls` records. Two of the plan's assumptions were wrong: `BufferUsage.INDIRECT` was not mapped, and a stencil reference and blend constants needed pipelines that read them, so a `StencilTest`, the two depth-stencil formats and `BlendMode.CONSTANT` joined the phase. The first lavapipe run of the new tests ended in an SDL assertion (a texture both `SAMPLER` and `GRAPHICS_STORAGE_READ`), which `TextureSpec` let through and now refuses. `GpuGameFeaturesTest` draws a command a compute pass wrote, a stencil mask, a constant mix, GPU copies, a sampled compute pass and a mesh displaced by a storage texture; green on lavapipe and the 1660 Ti. Not yet run by CI. Next: phase 2 |
| 2026-10-25 | **Phase 2 built** (ADR-0670). Present mode belongs to the window as a request and as the mode in effect: the claim is made in VSYNC and the window sets the swapchain to the request or its nearest fallback, keeping the request while on the CPU. The frame loop stops holding windows in MAILBOX or IMMEDIATE to the display; a per-window `FrameCap` holds them instead, with lateness counted from when the cap lets a frame go. `FrameStats.budgetHertz()` makes every `hud` budget a share of the cap where it is slower, and `pacing` shows both. `GpuDevice.features()` landed without ray tracing (D4 changed). The first lavapipe run found sample counts with a gap (1, 4, 8). Green on lavapipe and the 1660 Ti (`:gpu:gpuTest` 120); CI not yet run |
| 2026-10-25 | **Phase 5 built** (ADR-0671). `canvas3d render-scale= upscale= sharpness=` and `dev.goldberry.gpu.upscale` (`RenderScale`, `UpscaleFilter`, `Upscaler`). The plan said EASU and RCAS in compute; they are fragment passes, because the layer's `B8G8R8A8_UNORM` target is not a storage format everywhere. The port was written, then checked against upstream `ffx_fsr1.h`, and matches it but for RCAS's divisors, kept off zero against a NaN. `Fsr1Reference` reproduces it in Java: lavapipe matches exactly; the 1660 Ti is a level off a pass and three through EASU then RCAS, which the first NVIDIA run failed at a tolerance of 2 until the chain got its own, from RCAS's gain. Three goldens on lavapipe. `CompositeHarness.openResources()` for the leak check of a test outside `…gpu`. Green on lavapipe and the 1660 Ti (`:gpu:gpuTest` 133); CI not yet run. Next: phase 7 |
| 2026-10-25 | **Phase 7 built** (ADR-0672, ADR-0673). The plan asked for reflections and occlusion, which the hardware tier could not trace: it had no normal at a hit, and the 1660 Ti has no position fetch. The scene now keeps its face normals, and `traceLighting` adds occlusion rays and a reflection ray, matching the reference on both devices the first time; a one-bit change to the hash fails it, so the comparison is real. The showcase's GPU screen has a ray-traced room and a settings panel. Two plan items changed for the goldens: tracing starts off and asks for the device when chosen, and MSAA and anisotropy are fixed counts; Software waits for phase 3. The untraced room is three levels apart between NVIDIA and lavapipe on the floor's filtered texels, so its tolerance is 3. The new card moved five pictures that show the screen or the sidebar's counts. Green: `:gpu:check`, `:example:check`, `:example:gpuTest` and the ray-tracing tests on lavapipe and the 1660 Ti. Not in CI: `:example:gpuTest`. Next: phase 3, or HDR when a display is at hand |
| 2026-10-25 | Snapshot 78 and Qodana 82, the first runs of phases 1, 2, 5 and 7. The GPU tests passed on lavapipe on both Linux legs, the ray-tracing tests and `:example:test` on x64, and the Windows build. Four failures: (1) `checkMarkdown` on this file's trailing blank line. (2) macOS: Apple's GPUs have no `D24_UNORM_S8_UINT`, and `SdlGpuDeviceTest` asked every uncompressed format of a device; it now asks one depth-stencil format or both, as it does for BC and ASTC, which is what `GpuFeatures.stencilFormat()` already answered. This failure stopped the macOS lane before `:gpu:gpuTest`, so Metal has not run phases 1, 5 and 7's GPU tests yet. (3) Qodana: `Upscaler.close()` put nullable fields in an array of non-null ones, `Fsr1.easu` multiplied by one, and the layer's `Upscaler` joins the owned types in `profile.yaml`. (4) Outside the plan, Windows `:media`: `SubtitlePlaybackTest` read the cues once the clock reached a time, but a video-only clip's position is the hand-moved clock, not how far the demuxer has read, so a slow runner can get there before the cue's packet; it now waits for what should show |
| 2026-10-25 | Snapshot 79 and Qodana 83 on those fixes (`e390b6bf`): green on every job. **Metal ran the phases' GPU tests for the first time**: `:natives:gpuTest` 44 of 45 and `:gpu:gpuTest` 133 of 134, one aborted by its assumption in each and none failed, the FSR 1 goldens blessed on lavapipe among them. Left in CI: `:example:gpuTest`, which no lane runs |
| 2026-10-25 | Researched whether a cross-platform ray-tracing API could replace the per-platform backends (§1's new row, with its sources here): no. SDL closed its ray-tracing request ([libsdl-org/SDL#11147](https://github.com/libsdl-org/SDL/issues/11147)) and has not decided on native handles ([#10876](https://github.com/libsdl-org/SDL/issues/10876)). [wgpu](https://github.com/gfx-rs/wgpu/issues/6762) has experimental ray queries on Vulkan, DX12 and Metal, in Rust only ([wgpu-native](https://github.com/gfx-rs/wgpu-native)'s `ffi/wgpu.h` at 29.0.1.1 has no ray tracing). [MoltenVK#2771](https://github.com/KhronosGroup/MoltenVK/pull/2771) is open and opt-in (`MVK_CONFIG_ENABLE_EXPERIMENTAL_RAY_TRACING`), tried on M5 Macs, pipelines about 30 fps against 114 for ray queries in one tester's scene. [KosmicKrisp](https://docs.mesa3d.org/drivers/kosmickrisp.html) has no ray tracing. [Diligent](https://github.com/DiligentGraphics/DiligentCore)'s Metal backend is commercial; [The Forge](https://github.com/ConfettiFX/The-Forge) is a framework with its own shading language. [Slang](https://github.com/shader-slang/slang) reaches Metal's `intersection_query` from one ray-query shader. D3's platforms row corrected (Windows already has the hardware tier where its Vulkan driver does), phase 8 added |
| 2026-10-25 | **Phase 3 built** (ADR-0674), after the user chose option (a) for D2: a second backend behind `RayTracer`. Three packages: `raytrace.bvh` (a binned-SAH builder, the two levels laid out as words, a Java walk of them), `raytrace.compute` (the tier, five storage buffers, three compute shaders over one include) and `raytrace.tier` (the interfaces, the constants, the face normals and the output layouts both tiers share, moved from `raytrace.vulkan`). `GpuFrame` reads back buffers now (`BufferReadback`, one lifecycle with `Readback`), and `traceLighting` records into `LightingTargets` in a frame, which the room does in either tier. The Java walk matched the reference on its first run, and the shaders matched it on lavapipe and the 1660 Ti on theirs. `RayTracerTest` became a contract run on each tier. The room's panel offers Software, and the software tier on lavapipe matches the hardware tier's golden. Measured: on the 1660 Ti the software tier is half the hardware tier's speed on a shadow mask and a little faster on a frame's lighting, which the hardware tier copies back; on lavapipe it is as fast or faster, so `AUTO` takes the software tier where the hardware tier's device is the CPU. The new shaders' DXIL was compiled here (signed), the unchanged DXIL restored and the hashes added by hand. Green: `:gpu:test`, `:gpu:gpuTest` and `:example:gpuTest` on lavapipe and the 1660 Ti, `:example:test`, the ray-tracing tests in hardware on both. Next: phase 8's Windows hand test, or `:example:gpuTest` in CI |
| 2026-11-15 | Qodana 84, the first run of phase 3 (`992c8c21`), failed on two High findings: `RayTracer.update` and the frame's `traceLighting` returned `null` through `call`'s `Supplier` under `@NullMarked`. The void calls go through a `run(String, Runnable)` beside it now, both wording a `VulkanException` the same way; `RayTracerFailureTest` holds the wording and the cause with a refusing tier and no device (the constructor is package-private for it). The run's twelve new unused notes were all phase 3's internals with no caller: `depth()`, `node`/`triangle`/`instance` and the traversal's `meshes()`/`instances()` in `raytrace.bvh`, `ComputeScene.meshes()`/`top()`, and `device()` on `HardwareTier` and `VulkanRayTracer`; deleted with the fields they alone read. Green here: `:gpu:check` on the 1660 Ti (x11) and `:gpu:gpuTest` on lavapipe. Not yet run: Qodana itself |
