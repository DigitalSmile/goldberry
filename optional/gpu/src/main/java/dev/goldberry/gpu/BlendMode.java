package dev.goldberry.gpu;

import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuBlend;

/// How a pipeline's output meets what its target already holds.
public enum BlendMode {
    /// The output replaces the target: an opaque layer, a video picture, a 3D
    /// scene.
    REPLACE,
    /// Premultiplied "over": `src + dst × (1 − src.a)` on every channel. What
    /// the UI is composited with, since it is painted premultiplied, and what
    /// any premultiplied output wants.
    PREMULTIPLIED_OVER,
    /// Additive: `src + dst` on every channel. Particles, glows, light, drawn
    /// over a scene that keeps getting brighter where they overlap.
    ADDITIVE,
    /// A mix by the pass's [blend constants][RenderPass#setBlendConstants]:
    /// `src × c + dst × (1 − c)`, channel by channel. A cross-fade between two
    /// scenes, or a tint, changed per draw with no second pipeline.
    CONSTANT;

    SdlGpuBlend sdl() {
        return switch (this) {
            case REPLACE -> SdlGpuBlend.REPLACE;
            case PREMULTIPLIED_OVER -> SdlGpuBlend.PREMULTIPLIED_OVER;
            case ADDITIVE -> SdlGpuBlend.ADDITIVE;
            case CONSTANT -> SdlGpuBlend.CONSTANT;
        };
    }
}
