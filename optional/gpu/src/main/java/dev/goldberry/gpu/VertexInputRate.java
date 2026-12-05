package dev.goldberry.gpu;

import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuVertexInputRate;

/// Whether a vertex buffer's elements advance per vertex or per instance.
public enum VertexInputRate {
    /// One element per vertex.
    VERTEX,
    /// One element per instance: instanced drawing.
    INSTANCE;

    SdlGpuVertexInputRate sdl() {
        return switch (this) {
            case VERTEX -> SdlGpuVertexInputRate.VERTEX;
            case INSTANCE -> SdlGpuVertexInputRate.INSTANCE;
        };
    }
}
