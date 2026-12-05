package dev.goldberry.natives.sdl.gpu;

import java.lang.foreign.MemorySegment;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import dev.goldberry.natives.sdl.gpu.render.SdlGpuTarget;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuRegion;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuSampleCount;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureType;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureUsage;

/// A texture on a [SdlGpuDevice]: one or more layers, one or more mip levels,
/// and one or more samples per texel, of one [SdlGpuTextureType].
///
/// A 2D texture with more than one layer is SDL's `2D_ARRAY` type, and a cube
/// has six, its faces. A 3D texture has one layer and a depth, and its
/// sub-resources are its depth slices: where a method takes a `layer`, a
/// volume takes a slice. One with more than one sample is a render target only.
/// Level `n` is half the size of level `n - 1` on every axis, rounded down and
/// never below one texel.
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public final class SdlGpuTexture extends SdlGpuResource implements SdlGpuTarget {

    private final SdlGpuTextureType type;
    private final SdlGpuTextureFormat format;
    private final int width;
    private final int height;
    private final int depth;
    private final int layers;
    private final int mipLevels;
    private final SdlGpuSampleCount sampleCount;
    private final Set<SdlGpuTextureUsage> usages;

    SdlGpuTexture(
            SdlGpuDevice device,
            MemorySegment handle,
            SdlGpuTextureType type,
            SdlGpuTextureFormat format,
            int width,
            int height,
            int depth,
            int layers,
            int mipLevels,
            SdlGpuSampleCount sampleCount,
            Set<SdlGpuTextureUsage> usages) {
        super(device, handle);
        this.type = type;
        this.format = format;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.layers = layers;
        this.mipLevels = mipLevels;
        this.sampleCount = sampleCount;
        this.usages = Collections.unmodifiableSet(EnumSet.copyOf(usages));
    }

    /// What shape it is.
    public SdlGpuTextureType type() {
        return type;
    }

    /// The pixel format.
    public SdlGpuTextureFormat format() {
        return format;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    /// How many slices deep level 0 is: one for every type but 3D.
    public int depth() {
        return depth;
    }

    /// How many layers it has: one, more for an array, and six for a cube.
    public int layers() {
        return layers;
    }

    /// How many mip levels it has.
    public int mipLevels() {
        return mipLevels;
    }

    /// How many samples a texel has.
    public SdlGpuSampleCount sampleCount() {
        return sampleCount;
    }

    /// The width of mip level `level`, in texels.
    ///
    /// @throws IllegalArgumentException when there is no such level
    public int levelWidth(int level) {
        return Math.max(1, width >> requireLevel(level));
    }

    /// The height of mip level `level`, in texels.
    ///
    /// @throws IllegalArgumentException when there is no such level
    public int levelHeight(int level) {
        return Math.max(1, height >> requireLevel(level));
    }

    /// How many slices deep mip level `level` is: one for every type but 3D.
    ///
    /// @throws IllegalArgumentException when there is no such level
    public int levelDepth(int level) {
        return Math.max(1, depth >> requireLevel(level));
    }

    /// Checks `level` and `layer` name a sub-resource of this texture: for a
    /// 3D texture, `layer` is a depth slice of the level.
    ///
    /// @throws IllegalArgumentException when either is out of range
    public void requireSubresource(int level, int layer) {
        requireLevel(level);
        if (type == SdlGpuTextureType.THREE_D) {
            if (layer < 0 || layer >= levelDepth(level)) {
                throw new IllegalArgumentException(this + " has no slice " + layer + " at mip level " + level);
            }
        } else if (layer < 0 || layer >= layers) {
            throw new IllegalArgumentException(this + " has no layer " + layer);
        }
    }

    private int requireLevel(int level) {
        if (level < 0 || level >= mipLevels) {
            throw new IllegalArgumentException(this + " has no mip level " + level);
        }
        return level;
    }

    /// What the texture may be used for.
    public Set<SdlGpuTextureUsage> usages() {
        return usages;
    }

    /// How many bytes `region` of this texture takes, packed row after row: in
    /// rows of whole blocks, for a block-compressed format.
    public long byteSize(SdlGpuRegion region) {
        return format.byteSize(region.width(), region.height());
    }

    @Override
    void release(MemorySegment device, MemorySegment handle) {
        device().calls().resources().releaseGPUTexture().call(device, handle);
    }

    @Override
    public String toString() {
        return "SdlGpuTexture[" + format + " " + width + "x" + height
                + (type == SdlGpuTextureType.THREE_D ? "x" + depth : "")
                + (type == SdlGpuTextureType.CUBE ? " cube" : layers > 1 ? " x" + layers + " layers" : "")
                + (mipLevels > 1 ? ", " + mipLevels + " levels" : "")
                + (sampleCount != SdlGpuSampleCount.ONE ? ", " + sampleCount.samples() + " samples" : "")
                + "]";
    }
}
