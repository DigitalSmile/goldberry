package dev.goldberry.natives.sdl.gpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.natives.layout.Layouts;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuBufferUsage;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuCompareOp;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuCullMode;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuFrontFace;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuPipelineDescription;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuPrimitiveType;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuStencilOp;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuSwapchainComposition;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuAddressMode;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuFilter;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuSamplerDescription;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuShaderFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuRegion;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuSampleCount;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureType;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureUsage;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuIndexSize;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuVertexFormat;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuVertexInputRate;

/// The parts of the GPU wrappers that are values: no library, no device.
@DisplayName("SDL_GPU values")
class SdlGpuValuesTest {

    @Test
    @DisplayName("shader formats round-trip through SDL's bits, and unknown bits are ignored")
    void shaderFormatBits() {
        var all = EnumSet.allOf(SdlGpuShaderFormat.class);
        assertEquals(all, SdlGpuShaderFormat.decode(SdlGpuShaderFormat.mask(all)));
        // SDL_GPU_SHADERFORMAT_PRIVATE, bit 0, is the consoles' and not modelled.
        assertEquals(Set.of(), SdlGpuShaderFormat.decode(1));
        assertEquals(EnumSet.of(SdlGpuShaderFormat.MSL), SdlGpuShaderFormat.decode(SdlGpuShaderFormat.MSL.bit() | 1));
    }

    @ParameterizedTest
    @EnumSource(SdlGpuShaderFormat.class)
    @DisplayName("each shader format asks for itself by SDL's property name")
    void shaderFormatProperty(SdlGpuShaderFormat format) {
        assertEquals(
                "SDL.gpu.device.create.shaders." + format.name().toLowerCase(java.util.Locale.ROOT),
                format.createProperty());
    }

    @Test
    @DisplayName("texture usages or together")
    void usageMask() {
        assertEquals(
                0b11, SdlGpuTextureUsage.mask(EnumSet.of(SdlGpuTextureUsage.SAMPLER, SdlGpuTextureUsage.COLOR_TARGET)));
        assertEquals(0, SdlGpuTextureUsage.mask(Set.of()));
    }

    @ParameterizedTest
    @EnumSource(SdlGpuTextureFormat.class)
    @DisplayName("every texture format has a size and SDL's name")
    void textureFormats(SdlGpuTextureFormat format) {
        assertTrue(format.bytesPerBlock() > 0);
        if (format.isCompressed()) {
            assertThrows(UnsupportedOperationException.class, format::bytesPerPixel);
            assertEquals(4, format.blockWidth());
            assertEquals(4, format.blockHeight());
        } else {
            assertEquals(format.bytesPerBlock(), format.bytesPerPixel());
            assertEquals(1, format.blockWidth());
        }
        assertTrue(format.nativeName().startsWith("SDL_GPU_TEXTUREFORMAT_"));
    }

    @Test
    @DisplayName("compressed formats size regions in whole blocks, and sRGB formats say so")
    void blocksAndSrgb() {
        assertEquals(8, SdlGpuTextureFormat.BC1_RGBA_UNORM.bytesPerBlock());
        assertEquals(16, SdlGpuTextureFormat.BC7_RGBA_UNORM.bytesPerBlock());
        assertEquals(16, SdlGpuTextureFormat.BC7_RGBA_UNORM.byteSize(4, 4));
        assertEquals(16, SdlGpuTextureFormat.BC7_RGBA_UNORM.byteSize(1, 2), "a partial block is a block");
        assertEquals(8 * 3 * 2, SdlGpuTextureFormat.BC1_RGBA_UNORM.byteSize(12, 5));
        assertEquals(4 * 3 * 2, SdlGpuTextureFormat.R8G8B8A8_UNORM.byteSize(3, 2));
        assertTrue(SdlGpuTextureFormat.B8G8R8A8_UNORM_SRGB.isSrgb());
        assertTrue(SdlGpuTextureFormat.ASTC_4x4_UNORM_SRGB.isSrgb());
        assertFalse(SdlGpuTextureFormat.B8G8R8A8_UNORM.isSrgb());
        assertFalse(SdlGpuTextureFormat.R8G8B8A8_UNORM_SRGB.isCompressed());
        assertEquals("SDL_GPU_TEXTURETYPE_2D_ARRAY", SdlGpuTextureType.TWO_D_ARRAY.nativeName());
        assertEquals("SDL_GPU_TEXTURETYPE_3D", SdlGpuTextureType.THREE_D.nativeName());
        assertEquals("SDL_GPU_TEXTURETYPE_CUBE", SdlGpuTextureType.CUBE.nativeName());
    }

    @Test
    @DisplayName("a sampler description has no anisotropy unless asked, and takes 1 to 16")
    void samplerAnisotropy() {
        var plain = SdlGpuSamplerDescription.of(SdlGpuFilter.LINEAR, SdlGpuAddressMode.REPEAT);
        assertEquals(1f, plain.maxAnisotropy());
        assertFalse(plain.isAnisotropic());
        var slanted = new SdlGpuSamplerDescription(
                SdlGpuFilter.LINEAR, SdlGpuAddressMode.REPEAT, Optional.of(SdlGpuFilter.LINEAR), Optional.empty(), 16f);
        assertTrue(slanted.isAnisotropic());
        for (var bad : new float[] {Float.NaN, 0.5f, 16.5f}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new SdlGpuSamplerDescription(
                            SdlGpuFilter.LINEAR, SdlGpuAddressMode.REPEAT, Optional.empty(), Optional.empty(), bad),
                    () -> Float.toString(bad));
        }
    }

    @Test
    @DisplayName("only the depth formats are depth formats")
    void depthFormats() {
        for (var format : SdlGpuTextureFormat.values()) {
            assertEquals(format.name().startsWith("D"), format.isDepth(), format::toString);
        }
    }

    @Test
    @DisplayName("the pipeline enumerators name themselves as SDL's header does")
    void pipelineEnumeratorNames() {
        assertEquals("SDL_GPU_PRIMITIVETYPE_TRIANGLESTRIP", SdlGpuPrimitiveType.TRIANGLE_STRIP.nativeName());
        assertEquals("SDL_GPU_INDEXELEMENTSIZE_32BIT", SdlGpuIndexSize.UINT32.nativeName());
        assertEquals("SDL_GPU_VERTEXELEMENTFORMAT_UBYTE4_NORM", SdlGpuVertexFormat.UBYTE4_NORM.nativeName());
        assertEquals("SDL_GPU_COMPAREOP_LESS_OR_EQUAL", SdlGpuCompareOp.LESS_OR_EQUAL.nativeName());
        assertEquals("SDL_GPU_SAMPLERADDRESSMODE_MIRRORED_REPEAT", SdlGpuAddressMode.MIRRORED_REPEAT.nativeName());
        assertEquals("SDL_GPU_CULLMODE_BACK", SdlGpuCullMode.BACK.nativeName());
        assertEquals("SDL_GPU_FRONTFACE_CLOCKWISE", SdlGpuFrontFace.CLOCKWISE.nativeName());
        assertEquals("SDL_GPU_VERTEXINPUTRATE_INSTANCE", SdlGpuVertexInputRate.INSTANCE.nativeName());
        assertEquals("SDL_GPU_BUFFERUSAGE_INDEX", SdlGpuBufferUsage.INDEX.nativeName());
    }

    @Test
    @DisplayName("vertex formats and index sizes know their width, and buffer usages or together")
    void sizes() {
        assertEquals(12, SdlGpuVertexFormat.FLOAT3.bytes());
        assertEquals(4, SdlGpuVertexFormat.UBYTE4_NORM.bytes());
        assertEquals(2, SdlGpuIndexSize.UINT16.bytes());
        assertEquals(4, SdlGpuIndexSize.UINT32.bytes());
        assertEquals(3, SdlGpuBufferUsage.mask(EnumSet.of(SdlGpuBufferUsage.VERTEX, SdlGpuBufferUsage.INDEX)));
        assertEquals(0b111111, SdlGpuBufferUsage.mask(EnumSet.allOf(SdlGpuBufferUsage.class)), "indirect is bit 2");
    }

    @Test
    @DisplayName("storage usages, sample counts and the float formats name SDL's constants")
    void textureModelNames() {
        assertEquals("SDL_GPU_BUFFERUSAGE_COMPUTE_STORAGE_WRITE", SdlGpuBufferUsage.COMPUTE_STORAGE_WRITE.nativeName());
        assertEquals(
                "SDL_GPU_TEXTUREUSAGE_GRAPHICS_STORAGE_READ", SdlGpuTextureUsage.GRAPHICS_STORAGE_READ.nativeName());
        assertEquals("SDL_GPU_SAMPLECOUNT_4", SdlGpuSampleCount.FOUR.nativeName());
        assertEquals(SdlGpuSampleCount.EIGHT, SdlGpuSampleCount.of(8));
        assertEquals(1, SdlGpuSampleCount.ONE.samples());
        assertThrows(IllegalArgumentException.class, () -> SdlGpuSampleCount.of(3));
        assertEquals(8, SdlGpuTextureFormat.R16G16B16A16_FLOAT.bytesPerPixel());
        assertTrue(SdlGpuTextureFormat.R32_FLOAT.isFloat());
        assertTrue(SdlGpuTextureFormat.D32_FLOAT.isFloat());
        assertFalse(SdlGpuTextureFormat.R11G11B10_UFLOAT.isDepth());
        assertFalse(SdlGpuTextureFormat.B8G8R8A8_UNORM.isFloat());
    }

    @Test
    @DisplayName("a region is never empty or before the origin, and knows whether it fits")
    void regions() {
        var region = new SdlGpuRegion(2, 3, 4, 5);
        assertTrue(region.fitsIn(6, 8));
        assertFalse(region.fitsIn(5, 8));
        assertFalse(region.fitsIn(6, 7));
        assertFalse(new SdlGpuRegion(1, 1, Integer.MAX_VALUE, 1).fitsIn(Integer.MAX_VALUE, 2));
        assertThrows(IllegalArgumentException.class, () -> new SdlGpuRegion(0, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SdlGpuRegion(-1, 0, 1, 1));
    }

    @Test
    @DisplayName("options need a shader format, and the defaults are what the toolkit ships")
    void options() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new SdlGpuDevice.Options(Set.of(), false, false, Optional.empty()));
        var defaults = SdlGpuDevice.Options.defaults();
        assertEquals(
                EnumSet.of(SdlGpuShaderFormat.SPIRV, SdlGpuShaderFormat.DXIL, SdlGpuShaderFormat.MSL),
                defaults.shaderFormats());
        assertFalse(defaults.debugMode());
        assertTrue(defaults.preferLowPower());
        assertTrue(defaults.withDebugMode(true).debugMode());
        assertEquals(Optional.of("metal"), defaults.withDriver("metal").driver());
        assertThrows(
                UnsupportedOperationException.class,
                () -> defaults.shaderFormats().clear());
    }

    @Test
    @DisplayName("the stencil ops, compositions and depth-stencil formats name SDL's constants")
    void gamingNames() {
        assertEquals("SDL_GPU_STENCILOP_INCREMENT_AND_WRAP", SdlGpuStencilOp.INCREMENT_AND_WRAP.nativeName());
        assertEquals(1, SdlGpuStencilOp.KEEP.value(), "SDL's INVALID, 0, is not modelled");
        assertEquals(8, SdlGpuStencilOp.DECREMENT_AND_WRAP.value());
        assertEquals("SDL_GPU_SWAPCHAINCOMPOSITION_HDR10_ST2084", SdlGpuSwapchainComposition.HDR10_ST2084.nativeName());
        assertEquals(0, SdlGpuSwapchainComposition.SDR.value());
        assertEquals("SDL_GPU_BUFFERUSAGE_INDIRECT", SdlGpuBufferUsage.INDIRECT.nativeName());
        assertEquals(1 << 2, SdlGpuBufferUsage.INDIRECT.bit());
        for (var format : EnumSet.of(SdlGpuTextureFormat.D24_UNORM_S8_UINT, SdlGpuTextureFormat.D32_FLOAT_S8_UINT)) {
            assertTrue(format.isDepth(), format + " is a depth format");
            assertTrue(format.hasStencil(), format + " has a stencil");
        }
        assertFalse(SdlGpuTextureFormat.D32_FLOAT.hasStencil());
        assertFalse(SdlGpuTextureFormat.B8G8R8A8_UNORM.hasStencil());
        assertEquals(5, SdlGpuTextureFormat.D32_FLOAT_S8_UINT.bytesPerPixel(), "as SDL counts its texel");
    }

    @Test
    @DisplayName("the indirect commands and copy locations are the sizes SDL reads")
    void indirectLayouts() {
        assertEquals(16, Layouts.SDL_GPU_INDIRECT_DRAW_COMMAND.byteSize());
        assertEquals(20, Layouts.SDL_GPU_INDEXED_INDIRECT_DRAW_COMMAND.byteSize());
        assertEquals(12, Layouts.SDL_GPU_INDIRECT_DISPATCH_COMMAND.byteSize());
        assertEquals(32, Layouts.SDL_GPU_TEXTURE_LOCATION.byteSize(), "a pointer and five words, padded");
        assertEquals(16, Layouts.SDL_GPU_BUFFER_LOCATION.byteSize());
        assertTrue(Layouts.registry().contains(Layouts.SDL_GPU_TEXTURE_LOCATION), "the probe checks it");
    }

    @Test
    @DisplayName("a stencil test's masks are bytes, and it needs a depth format with a stencil")
    void stencilTests() {
        var keep = SdlGpuStencilOp.KEEP;
        var test = new SdlGpuPipelineDescription.StencilTest(SdlGpuCompareOp.EQUAL, keep, keep, keep, 0xFF, 0);
        assertEquals(0xFF, test.readMask());
        assertThrows(
                IllegalArgumentException.class,
                () -> new SdlGpuPipelineDescription.StencilTest(SdlGpuCompareOp.EQUAL, keep, keep, keep, 256, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SdlGpuPipelineDescription.StencilTest(SdlGpuCompareOp.EQUAL, keep, keep, keep, 0, -1));
    }

    @Test
    @DisplayName("an adapter's fields are never null")
    void adapters() {
        var adapter = new SdlGpuAdapter("llvmpipe", "llvmpipe", "Mesa 26.0.8", "");
        assertEquals("llvmpipe", adapter.name());
        assertThrows(NullPointerException.class, () -> new SdlGpuAdapter(null, "", "", ""));
    }

    @Test
    @DisplayName("a missing device skips unless the run required one")
    void requirement() {
        assertInstanceOf(GpuDeviceRequirement.Skip.class, GpuDeviceRequirement.decide(null, "no driver", false));
        var fail =
                assertInstanceOf(GpuDeviceRequirement.Fail.class, GpuDeviceRequirement.decide(null, "no driver", true));
        assertTrue(fail.reason().contains("no driver"));
    }
}
