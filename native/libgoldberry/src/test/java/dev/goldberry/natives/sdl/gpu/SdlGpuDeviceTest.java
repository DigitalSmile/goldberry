package dev.goldberry.natives.sdl.gpu;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.MemorySegment;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlVideo;
import dev.goldberry.natives.sdl.SdlWindowHandle;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuBufferUsage;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuTransferUsage;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuCompareOp;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuPresentMode;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuSwapchainComposition;
import dev.goldberry.natives.sdl.gpu.render.SdlGpuDepthTarget;
import dev.goldberry.natives.sdl.gpu.render.SdlGpuLoad;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuAddressMode;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuFilter;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuSamplerDescription;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuShaderFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuRegion;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuSampleCount;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureLocation;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureType;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureUsage;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureView;
import dev.goldberry.natives.sdl.window.SdlWindowFlag;

/// `SDL_GPU` through the wrappers, on a real device: Metal on macOS, Vulkan
/// under lavapipe on the GPU lane.
///
/// The proof that the device works is here: a texture cleared to a known colour
/// and downloaded reads back byte for byte, and pixels uploaded come back
/// unchanged.
///
/// Tagged `gpu`, so the ordinary `test` task leaves it to `:native:libgoldberry:gpuTest`,
/// which runs it on the JVM's first thread as macOS needs ([GpuTestLauncher]).
@Tag(GpuTestLauncher.TAG)
@DisplayName("SdlGpuDevice, on a real device")
class SdlGpuDeviceTest {

    private static final Set<SdlGpuTextureUsage> TARGET =
            EnumSet.of(SdlGpuTextureUsage.COLOR_TARGET, SdlGpuTextureUsage.SAMPLER);

    private static SdlGpuDevice device;

    @BeforeAll
    static void createDevice() {
        device = GpuDeviceRequirement.enforce();
    }

    @AfterAll
    static void destroyDevice() {
        // Skipped before SDL was reached: nothing to give back, and no library to
        // call. Calling it anyway failed the class, and a build without it.
        if (device == null) {
            return;
        }
        device.close();
        Sdl.get().quit();
    }

    @AfterEach
    void nothingLeaks() {
        assertEquals(0, device.openResources(), "a test left a resource open");
    }

    @Test
    @DisplayName("names its driver, one SDL compiled in, and takes a format that was asked for")
    void describesItself() {
        assertTrue(SdlGpuDevice.compiledDrivers().contains(device.driver()), device.driver());
        assertFalse(device.shaderFormats().isEmpty());
        assertTrue(
                device.shaderFormats().stream()
                        .anyMatch(SdlGpuDevice.Options.defaults().shaderFormats()::contains),
                device.shaderFormats()::toString);
    }

    @Test
    @DisplayName("makes every format the toolkit uses, as a sampled texture")
    void supportsTheFormatsTheToolkitUses() {
        for (var format : SdlGpuTextureFormat.values()) {
            if (!format.isCompressed() && !format.hasStencil()) {
                assertTrue(device.supports(format, EnumSet.of(SdlGpuTextureUsage.SAMPLER)), format::toString);
            }
        }
        // A device decodes one family of compressed formats or both: BC on
        // desktop GPUs, ASTC on Apple's and mobile ones.
        var sampled = EnumSet.of(SdlGpuTextureUsage.SAMPLER);
        assertTrue(device.supports(SdlGpuTextureFormat.BC7_RGBA_UNORM, sampled)
                || device.supports(SdlGpuTextureFormat.ASTC_4x4_UNORM, sampled));
        // And one depth-stencil format or both: Apple's GPUs have no
        // D24_UNORM_S8_UINT, which is what GpuFeatures.stencilFormat() is for.
        assertTrue(device.supports(SdlGpuTextureFormat.D24_UNORM_S8_UINT, sampled)
                || device.supports(SdlGpuTextureFormat.D32_FLOAT_S8_UINT, sampled));
        assertTrue(device.supports(SdlGpuTextureType.CUBE, SdlGpuTextureFormat.B8G8R8A8_UNORM, sampled));
        assertTrue(device.supports(SdlGpuTextureType.THREE_D, SdlGpuTextureFormat.R8G8B8A8_UNORM, sampled));
    }

    @Test
    @DisplayName("makes cubes and volumes, whose slices are the sub-resources, and refuses shapes SDL would")
    void cubesAndVolumes() {
        var sampled = EnumSet.of(SdlGpuTextureUsage.SAMPLER);
        try (var cube = device.createTexture(
                        SdlGpuTextureType.CUBE,
                        SdlGpuTextureFormat.B8G8R8A8_UNORM,
                        8,
                        8,
                        6,
                        4,
                        SdlGpuSampleCount.ONE,
                        sampled);
                var volume = device.createTexture(
                        SdlGpuTextureType.THREE_D,
                        SdlGpuTextureFormat.R8G8B8A8_UNORM,
                        2,
                        2,
                        4,
                        3,
                        SdlGpuSampleCount.ONE,
                        sampled)) {
            assertEquals(SdlGpuTextureType.CUBE, cube.type());
            assertEquals(6, cube.layers());
            assertEquals(1, cube.depth());
            cube.requireSubresource(3, 5);
            assertEquals(1, volume.layers());
            assertEquals(4, volume.depth());
            assertEquals(2, volume.levelDepth(1));
            assertEquals(1, volume.levelDepth(2));
            volume.requireSubresource(0, 3);
            volume.requireSubresource(1, 1);
            assertThrows(IllegalArgumentException.class, () -> volume.requireSubresource(1, 2), "level 1 is 2 deep");
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> device.createTexture(
                        SdlGpuTextureType.CUBE,
                        SdlGpuTextureFormat.B8G8R8A8_UNORM,
                        8,
                        4,
                        6,
                        1,
                        SdlGpuSampleCount.ONE,
                        sampled),
                "not square");
        assertThrows(
                IllegalArgumentException.class,
                () -> device.createTexture(
                        SdlGpuTextureType.TWO_D,
                        SdlGpuTextureFormat.B8G8R8A8_UNORM,
                        8,
                        8,
                        2,
                        1,
                        SdlGpuSampleCount.ONE,
                        sampled),
                "a 2D texture of two layers");
        assertThrows(
                IllegalArgumentException.class,
                () -> device.createTexture(
                        SdlGpuTextureFormat.BC7_RGBA_UNORM,
                        8,
                        8,
                        EnumSet.of(SdlGpuTextureUsage.SAMPLER, SdlGpuTextureUsage.COLOR_TARGET)),
                "a compressed texture is only sampled");
        assertThrows(
                IllegalArgumentException.class,
                () -> device.createTexture(SdlGpuTextureFormat.BC7_RGBA_UNORM, 6, 8, sampled),
                "not whole blocks");
    }

    @Test
    @DisplayName("says one sample is always supported, and asks the driver for the rest")
    void supportsSampleCounts() {
        for (var format : SdlGpuTextureFormat.values()) {
            assertTrue(device.supportsSamples(format, SdlGpuSampleCount.ONE), format::toString);
        }
        // Every desktop driver multisamples the two formats a board renders
        // with, which is what makes 4x a safe default to ask for.
        assertTrue(device.supportsSamples(SdlGpuTextureFormat.B8G8R8A8_UNORM, SdlGpuSampleCount.FOUR));
        assertTrue(device.supportsSamples(SdlGpuTextureFormat.D32_FLOAT, SdlGpuSampleCount.FOUR));
    }

    @Test
    @DisplayName("clears a texture to a colour that downloads byte for byte")
    void clearsAndDownloads() {
        // 51/255 is 0.2 in the float, and 51 again in the byte: no rounding for
        // two drivers to disagree about.
        try (var texture = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 16, 8, TARGET);
                var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, 16 * 8 * 4)) {
            var commands = device.acquireCommandBuffer();
            commands.clear(texture, 1f, 0f, 51 / 255f, 1f);
            try (var pass = commands.beginCopyPass()) {
                pass.download(texture, SdlGpuRegion.of(texture), download, 0);
            }
            try (var fence = commands.submitWithFence()) {
                fence.await();
            }
            var pixels = download.map(false);
            for (var i = 0; i < 16 * 8; i++) {
                // B, G, R, A in memory.
                assertEquals(51, Byte.toUnsignedInt(pixels.get(i * 4)), "blue of pixel " + i);
                assertEquals(0, Byte.toUnsignedInt(pixels.get(i * 4 + 1)), "green of pixel " + i);
                assertEquals(255, Byte.toUnsignedInt(pixels.get(i * 4 + 2)), "red of pixel " + i);
                assertEquals(255, Byte.toUnsignedInt(pixels.get(i * 4 + 3)), "alpha of pixel " + i);
            }
            download.unmap();
        }
    }

    @Test
    @DisplayName("uploads into a region and downloads the same bytes back")
    void uploadsAndDownloadsARegion() {
        var region = new SdlGpuRegion(8, 4, 20, 10);
        var bytes = new byte[20 * 10 * 4];
        new Random(4).nextBytes(bytes);
        try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 32, 16, TARGET);
                var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
            upload.map(false).put(bytes);
            upload.unmap();
            var commands = device.acquireCommandBuffer();
            try (var pass = commands.beginCopyPass()) {
                pass.upload(upload, 0, texture, region, false);
                pass.download(texture, region, download, 0);
            }
            try (var fence = commands.submitWithFence()) {
                fence.await();
            }
            var back = new byte[bytes.length];
            download.map(false).get(back);
            download.unmap();
            assertArrayEquals(bytes, back);
        }
    }

    /// What painting in place rests on: an upload buffer mapped without
    /// cycling is the same memory each time, and it still holds last frame's
    /// pixels after the GPU copied from it. SDL's sources work that way on all
    /// three drivers; its header does not promise it, so an SDL update that
    /// changes it fails here rather than on a screen.
    @Test
    @DisplayName("maps an upload buffer at one address without cycling, keeping its bytes across a copy")
    void mapsAnUploadBufferInPlace() {
        var region = new SdlGpuRegion(0, 0, 32, 16);
        var bytes = new byte[32 * 16 * 4];
        new Random(12).nextBytes(bytes);
        try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 32, 16, TARGET);
                var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length)) {
            var first = upload.map(false);
            var address = MemorySegment.ofBuffer(first).address();
            first.put(bytes);
            upload.unmap();
            var again = upload.map(false);
            assertEquals(address, MemorySegment.ofBuffer(again).address(), "mapped twice on " + device.driver());
            upload.unmap();
            var commands = device.acquireCommandBuffer();
            try (var pass = commands.beginCopyPass()) {
                pass.upload(upload, 0, texture, region, false);
            }
            try (var fence = commands.submitWithFence()) {
                fence.await();
            }
            var after = upload.map(false);
            assertEquals(address, MemorySegment.ofBuffer(after).address(), "after a copy on " + device.driver());
            var kept = new byte[bytes.length];
            after.get(kept);
            upload.unmap();
            assertArrayEquals(bytes, kept, "what was written before the copy");
        }
    }

    @Test
    @DisplayName("both mapping modes must release the upload buffer before recording a copy")
    void uploadsOnlyAfterUnmapping() {
        var region = new SdlGpuRegion(0, 0, 16, 8);
        var bytes = new byte[16 * 8 * 4];
        new Random(13).nextBytes(bytes);
        try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 16, 8, TARGET);
                var persistent = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                var ordinary = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
            var painted = persistent.mapPersistently();
            painted.put(bytes);
            assertTrue(persistent.isPersistentlyMapped());
            ordinary.map(false);
            assertFalse(ordinary.isPersistentlyMapped());
            var commands = device.acquireCommandBuffer();
            try (var pass = commands.beginCopyPass()) {
                assertThrows(IllegalStateException.class, () -> pass.upload(ordinary, 0, texture, region, false));
                assertThrows(IllegalStateException.class, () -> pass.upload(persistent, 0, texture, region, false));
                persistent.unmap();
                assertFalse(persistent.isPersistentlyMapped());
                assertThrows(IllegalStateException.class, () -> painted.get(0));
                pass.upload(persistent, 0, texture, region, false);
                pass.download(texture, region, download, 0);
            }
            try (var fence = commands.submitWithFence()) {
                fence.await();
            }
            var back = new byte[bytes.length];
            download.map(false).get(back);
            download.unmap();
            assertArrayEquals(bytes, back);
            assertThrows(IllegalStateException.class, download::mapPersistently, "only an upload buffer");
            assertEquals(bytes[0], persistent.mapPersistently().get(0));
        }
    }

    @Test
    @DisplayName("round-trips 16-bit planes, as a 10-bit video's luma will travel")
    void roundTripsSixteenBitPlanes() {
        var region = new SdlGpuRegion(0, 0, 8, 8);
        var bytes = new byte[8 * 8 * 2];
        new Random(10).nextBytes(bytes);
        try (var texture = device.createTexture(
                        SdlGpuTextureFormat.R16_UNORM, 8, 8, EnumSet.of(SdlGpuTextureUsage.SAMPLER));
                var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
            upload.map(false).put(bytes);
            upload.unmap();
            var commands = device.acquireCommandBuffer();
            try (var pass = commands.beginCopyPass()) {
                pass.upload(upload, 0, texture, region, false);
                pass.download(texture, region, download, 0);
            }
            try (var fence = commands.submitWithFence()) {
                fence.await();
            }
            var back = new byte[bytes.length];
            download.map(false).get(back);
            download.unmap();
            assertArrayEquals(bytes, back);
        }
    }

    @Nested
    @DisplayName("blits")
    class Blits {

        @Test
        @DisplayName("copy a region into another texture exactly, when the sizes agree")
        void copiesExactly() {
            var bytes = new byte[8 * 8 * 4];
            new Random(8).nextBytes(bytes);
            var whole = new SdlGpuRegion(0, 0, 8, 8);
            try (var source = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET);
                    var destination = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 16, 16, TARGET);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
                upload.map(false).put(bytes);
                upload.unmap();
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginCopyPass()) {
                    pass.upload(upload, 0, source, whole, false);
                }
                var placed = new SdlGpuRegion(4, 6, 8, 8);
                commands.blit(source, whole, destination, placed, SdlGpuFilter.NEAREST);
                try (var pass = commands.beginCopyPass()) {
                    pass.download(destination, placed, download, 0);
                }
                try (var fence = commands.submitWithFence()) {
                    fence.await();
                }
                var back = new byte[bytes.length];
                download.map(false).get(back);
                download.unmap();
                assertArrayEquals(bytes, back);
            }
        }

        @Test
        @DisplayName("refuse a source that cannot be sampled, and regions outside their texture")
        void refusesBadBlits() {
            try (var sampled = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET);
                    var targetOnly = device.createTexture(
                            SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, EnumSet.of(SdlGpuTextureUsage.COLOR_TARGET));
                    var samplerOnly = device.createTexture(
                            SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, EnumSet.of(SdlGpuTextureUsage.SAMPLER))) {
                var whole = new SdlGpuRegion(0, 0, 8, 8);
                var commands = device.acquireCommandBuffer();
                assertThrows(
                        IllegalArgumentException.class,
                        () -> commands.blit(targetOnly, whole, sampled, whole, SdlGpuFilter.NEAREST));
                assertThrows(
                        IllegalArgumentException.class,
                        () -> commands.blit(sampled, whole, samplerOnly, whole, SdlGpuFilter.NEAREST));
                assertThrows(
                        IllegalArgumentException.class,
                        () -> commands.blit(
                                sampled, new SdlGpuRegion(4, 4, 8, 8), targetOnly, whole, SdlGpuFilter.NEAREST));
                assertThrows(
                        IllegalArgumentException.class,
                        () -> commands.blit(
                                sampled, whole, targetOnly, new SdlGpuRegion(1, 0, 8, 8), SdlGpuFilter.NEAREST));
                commands.cancel();
            }
        }
    }

    @Test
    @DisplayName("names its adapter, waits for idle, and names its textures and buffers")
    void adapterIdleAndNames() {
        var adapter = device.adapter();
        assertFalse(adapter.name().isBlank(), "every driver here names its adapter: " + adapter);
        device.waitForIdle();
        try (var texture = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET);
                var buffer = device.createBuffer(EnumSet.of(SdlGpuBufferUsage.VERTEX), 64);
                var fence = device.acquireCommandBuffer().submitWithFence()) {
            device.setName(texture, "scene colour");
            device.setName(buffer, "cube vertices");
            assertThrows(IllegalArgumentException.class, () -> device.setName(fence, "a fence"), "no name to set");
            fence.await();
        }
    }

    @Nested
    @DisplayName("copies on the GPU")
    class Copies {

        @Test
        @DisplayName("move a box of texels between textures, and bytes between buffers, exactly")
        void copyExactly() {
            var bytes = new byte[8 * 8 * 4];
            new Random(26).nextBytes(bytes);
            var whole = new SdlGpuRegion(0, 0, 8, 8);
            var storage = EnumSet.of(SdlGpuBufferUsage.VERTEX);
            try (var source = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET);
                    var destination = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 16, 16, TARGET);
                    var first = device.createBuffer(storage, bytes.length);
                    var second = device.createBuffer(storage, bytes.length + 64);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                    var pixels = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length);
                    var words = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
                upload.map(false).put(bytes);
                upload.unmap();
                var commands = device.acquireCommandBuffer();
                var placed = new SdlGpuRegion(4, 6, 8, 8);
                try (var pass = commands.beginCopyPass()) {
                    pass.upload(upload, 0, source, whole, false);
                    pass.uploadToBuffer(upload, 0, first, 0, bytes.length, false);
                    pass.copyTexture(
                            SdlGpuTextureLocation.of(source),
                            new SdlGpuTextureLocation(destination, 0, 0, placed.x(), placed.y()),
                            8,
                            8,
                            false);
                    pass.copyBuffer(first, 0, second, 64, bytes.length, false);
                }
                try (var pass = commands.beginCopyPass()) {
                    pass.download(destination, placed, pixels, 0);
                    pass.downloadFromBuffer(second, 64, bytes.length, words, 0);
                }
                try (var fence = commands.submitWithFence()) {
                    fence.await();
                }
                var back = new byte[bytes.length];
                pixels.map(false).get(back);
                pixels.unmap();
                assertArrayEquals(bytes, back, "the texels, where they were placed");
                words.map(false).get(back);
                words.unmap();
                assertArrayEquals(bytes, back, "the bytes, 64 into the second buffer");
            }
        }

        @Test
        @DisplayName("refuse other formats, multisampled ends, boxes outside, parts of words and overlaps")
        void refusesBadCopies() {
            var storage = EnumSet.of(SdlGpuBufferUsage.VERTEX);
            try (var bgra = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET);
                    var rgba = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 8, 8, TARGET);
                    var buffer = device.createBuffer(storage, 64);
                    var other = device.createBuffer(storage, 64)) {
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginCopyPass()) {
                    var origin = SdlGpuTextureLocation.of(bgra);
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.copyTexture(origin, SdlGpuTextureLocation.of(rgba), 8, 8, false),
                            "the formats differ");
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.copyTexture(origin, origin, 4, 4, false),
                            "a level and layer onto itself");
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.copyTexture(origin, new SdlGpuTextureLocation(rgba, 0, 0, 4, 4), 8, 8, false),
                            "past the destination's edge");
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.copyTexture(origin, new SdlGpuTextureLocation(bgra, 1, 0, 0, 0), 1, 1, false),
                            "no level 1");
                    assertThrows(IllegalArgumentException.class, () -> pass.copyBuffer(buffer, 0, other, 0, 6, false));
                    assertThrows(IllegalArgumentException.class, () -> pass.copyBuffer(buffer, 2, other, 0, 8, false));
                    assertThrows(
                            IllegalArgumentException.class, () -> pass.copyBuffer(buffer, 0, other, 32, 64, false));
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.copyBuffer(buffer, 0, buffer, 16, 32, false),
                            "overlapping ranges of one buffer");
                    pass.copyBuffer(buffer, 0, buffer, 32, 32, false);
                }
                commands.cancel();
            }
        }
    }

    @Nested
    @DisplayName("a claimed window")
    class ClaimedWindow {

        private SdlWindowHandle window;

        @BeforeEach
        void createWindow() {
            window = SdlVideo.get().createWindow("goldberry gpu test", 64, 48, EnumSet.of(SdlWindowFlag.HIDDEN));
        }

        @AfterEach
        void destroyWindow() {
            SdlVideo.get().destroyWindow(window);
        }

        @Test
        @DisplayName("presents in VSYNC, has a swapchain format, and can be released and claimed again")
        void claimsAndReleases() {
            try (var claimed = device.claimWindow(window)) {
                assertEquals(window, claimed.window());
                assertEquals(SdlGpuPresentMode.VSYNC, claimed.presentMode());
                assertTrue(claimed.supports(SdlGpuPresentMode.VSYNC));
                assertTrue(claimed.textureFormat().isPresent(), "an SDR swapchain is 8-bit BGRA or RGBA");
                claimed.setPresentMode(SdlGpuPresentMode.VSYNC);
                // SDL would count a second claim by the same device; it is refused.
                assertThrows(IllegalStateException.class, () -> device.claimWindow(window));
                // Another device's claim is SDL's to refuse.
                try (var second = SdlGpuDevice.create(SdlGpuDevice.Options.defaults())) {
                    assertThrows(SdlException.class, () -> second.claimWindow(window));
                }
            }
            try (var again = device.claimWindow(window)) {
                assertFalse(again.isClosed());
            }
        }

        @Test
        @DisplayName("gives the window back so its surface can be painted again")
        void surfaceAfterRelease() {
            SdlVideo.get().invalidateSurface(window);
            device.claimWindow(window).close();
            var surface = SdlVideo.get().acquireSurface(window);
            assertTrue(surface.width() > 0 && surface.height() > 0);
            SdlVideo.get().invalidateSurface(window);
        }

        @Test
        @DisplayName("acquires a texture of the window's size, or none for a hidden window, and presents")
        void acquiresAndPresents() {
            try (var claimed = device.claimWindow(window);
                    var ui = device.createTexture(SdlGpuTextureFormat.B8G8R8A8_UNORM, 8, 8, TARGET)) {
                var commands = device.acquireCommandBuffer();
                var texture = commands.acquireSwapchainTexture(claimed);
                if (texture.isPresent()) {
                    assertThrows(IllegalStateException.class, commands::cancel);
                    assertFalse(commands.isFinished());
                    var pixels = SdlVideo.get().windowSizeInPixels(window);
                    assertEquals(pixels.width(), texture.get().width());
                    assertEquals(pixels.height(), texture.get().height());
                    commands.clear(texture.get(), 0, 0, 0, 1);
                    commands.blit(
                            ui,
                            new SdlGpuRegion(0, 0, 8, 8),
                            texture.get(),
                            new SdlGpuRegion(
                                    0, 0, texture.get().width(), texture.get().height()),
                            SdlGpuFilter.LINEAR);
                }
                texture.ifPresent(frame -> {
                    var other = device.acquireCommandBuffer();
                    assertThrows(IllegalArgumentException.class, () -> other.clear(frame, 0, 0, 0, 1));
                    other.cancel();
                });
                commands.submit();
                texture.ifPresent(presented ->
                        assertThrows(IllegalStateException.class, () -> commands.clear(presented, 0, 0, 0, 1)));
            }
        }

        @Test
        @DisplayName("presents SDR always, and answers for the HDR compositions without failing")
        void compositions() {
            try (var claimed = device.claimWindow(window)) {
                assertTrue(claimed.supports(SdlGpuSwapchainComposition.SDR));
                for (var composition : SdlGpuSwapchainComposition.values()) {
                    // The display's to grant: asked, and whatever it says is an answer.
                    claimed.supports(composition);
                }
            }
        }

        @Test
        @DisplayName("is released by its device when the device closes first")
        void releasedWithTheDevice() {
            var second = SdlGpuDevice.create(SdlGpuDevice.Options.defaults());
            var claimed = second.claimWindow(window);
            second.close();
            assertTrue(claimed.isClosed());
            device.claimWindow(window).close();
        }

        @Test
        @DisplayName("refuses frames in flight outside 1 to 3")
        void framesInFlight() {
            device.setAllowedFramesInFlight(2);
            assertThrows(IllegalArgumentException.class, () -> device.setAllowedFramesInFlight(0));
            assertThrows(IllegalArgumentException.class, () -> device.setAllowedFramesInFlight(4));
        }
    }

    @Nested
    @DisplayName("buffers, depth targets and debug groups")
    class BuffersDepthAndDebug {

        @Test
        @DisplayName("upload into a buffer at an offset and download the same bytes back")
        void bufferRoundTrip() {
            var bytes = new byte[96];
            new Random(96).nextBytes(bytes);
            try (var buffer = device.createBuffer(EnumSet.of(SdlGpuBufferUsage.VERTEX), 128);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, bytes.length);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, bytes.length)) {
                upload.map(false).put(bytes);
                upload.unmap();
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginCopyPass()) {
                    pass.uploadToBuffer(upload, 0, buffer, 32, bytes.length, false);
                    pass.downloadFromBuffer(buffer, 32, bytes.length, download, 0);
                }
                try (var fence = commands.submitWithFence()) {
                    fence.await();
                }
                var back = new byte[bytes.length];
                download.map(false).get(back);
                download.unmap();
                assertArrayEquals(bytes, back);
                assertEquals(128, buffer.size());
                assertEquals(EnumSet.of(SdlGpuBufferUsage.VERTEX), buffer.usages());
            }
        }

        @Test
        @DisplayName("refuse buffer copies that do not fit, the wrong direction, and a mapped transfer buffer")
        void refusesBadBufferCopies() {
            try (var buffer = device.createBuffer(EnumSet.of(SdlGpuBufferUsage.INDEX), 16);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 32);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, 32)) {
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginCopyPass()) {
                    assertThrows(
                            IllegalArgumentException.class, () -> pass.uploadToBuffer(upload, 0, buffer, 8, 16, false));
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.uploadToBuffer(upload, 24, buffer, 0, 16, false));
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.uploadToBuffer(download, 0, buffer, 0, 16, false));
                    assertThrows(
                            IllegalArgumentException.class, () -> pass.uploadToBuffer(upload, 0, buffer, 0, 0, false));
                    upload.map(false);
                    assertThrows(
                            IllegalStateException.class, () -> pass.uploadToBuffer(upload, 0, buffer, 0, 16, false));
                    upload.unmap();
                }
                commands.cancel();
            }
            assertThrows(
                    IllegalArgumentException.class, () -> device.createBuffer(EnumSet.of(SdlGpuBufferUsage.VERTEX), 0));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createBuffer(EnumSet.noneOf(SdlGpuBufferUsage.class), 4));
        }

        @Test
        @DisplayName("clear a depth target of the colour target's size, and refuse one of another size or format")
        void depthTargets() {
            var depthUsage = EnumSet.of(SdlGpuTextureUsage.DEPTH_STENCIL_TARGET);
            try (var colour = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 8, 8, TARGET);
                    var depth = device.createTexture(SdlGpuTextureFormat.D16_UNORM, 8, 8, depthUsage);
                    var small = device.createTexture(SdlGpuTextureFormat.D32_FLOAT, 4, 4, depthUsage)) {
                var commands = device.acquireCommandBuffer();
                commands.beginRenderPass(colour, SdlGpuLoad.clear(0, 0, 0, 1), SdlGpuDepthTarget.clear(depth, 1))
                        .close();
                assertThrows(
                        IllegalArgumentException.class,
                        () -> commands.beginRenderPass(colour, SdlGpuLoad.keep(), SdlGpuDepthTarget.keep(small)));
                commands.submit();
                assertThrows(IllegalArgumentException.class, () -> SdlGpuDepthTarget.clear(colour, 1));
                assertThrows(IllegalArgumentException.class, () -> SdlGpuDepthTarget.clear(depth, 2));
            }
        }

        @Test
        @DisplayName("keep debug groups balanced, and end the ones a pass leaves open with it")
        void debugGroups() {
            try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET)) {
                var commands = device.acquireCommandBuffer();
                assertThrows(IllegalStateException.class, commands::popDebugGroup);
                commands.pushDebugGroup("frame");
                commands.insertDebugLabel("before the pass");
                assertThrows(IllegalStateException.class, commands::submit);
                var pass = commands.beginRenderPass(texture, SdlGpuLoad.keep());
                assertThrows(IllegalStateException.class, commands::popDebugGroup, "the group began outside the pass");
                commands.pushDebugGroup("layer");
                commands.pushDebugGroup("left open");
                commands.popDebugGroup();
                assertEquals(2, commands.debugDepth());
                assertThrows(IllegalStateException.class, pass::close, "a group begun in the pass is still open");
                assertEquals(1, commands.debugDepth(), "the pass's group was ended with it");
                commands.popDebugGroup();
                commands.submit();
                assertThrows(IllegalStateException.class, () -> commands.pushDebugGroup("late"));
            }
        }
    }

    @Nested
    @DisplayName("checks SDL's rules in Java, before SDL is called")
    class Rules {

        @Test
        @DisplayName("a command buffer is used once")
        void usedOnce() {
            var commands = device.acquireCommandBuffer();
            commands.submit();
            assertTrue(commands.isFinished());
            assertThrows(IllegalStateException.class, commands::submit);
            assertThrows(IllegalStateException.class, commands::beginCopyPass);
            assertThrows(IllegalStateException.class, commands::cancel);
        }

        @Test
        @DisplayName("nothing else is recorded while a copy pass is open, and cancelling waits for it")
        void onePassAtATime() {
            try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET)) {
                var commands = device.acquireCommandBuffer();
                var pass = commands.beginCopyPass();
                assertThrows(IllegalStateException.class, () -> commands.clear(texture, 0, 0, 0, 1));
                assertThrows(IllegalStateException.class, commands::beginCopyPass);
                assertThrows(IllegalStateException.class, commands::submit);
                pass.close();
                assertThrows(
                        IllegalStateException.class, () -> pass.download(texture, SdlGpuRegion.of(texture), null, 0));
                commands.cancel();
            }
        }

        @Test
        @DisplayName("a mapped buffer, a region outside the texture, and bytes that do not fit are refused")
        void refusesBadCopies() {
            try (var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 64);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, 64)) {
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginCopyPass()) {
                    var whole = SdlGpuRegion.of(texture);
                    upload.map(false);
                    assertThrows(IllegalStateException.class, () -> pass.upload(upload, 0, texture, whole, false));
                    upload.unmap();
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.upload(upload, 0, texture, new SdlGpuRegion(2, 2, 4, 4), false));
                    assertThrows(IllegalArgumentException.class, () -> pass.upload(upload, 4, texture, whole, false));
                    var pixel = new SdlGpuRegion(0, 0, 1, 1);
                    assertThrows(IllegalArgumentException.class, () -> pass.upload(upload, 1, texture, pixel, false));
                    pass.upload(upload, 4, texture, pixel, false);
                    assertThrows(IllegalArgumentException.class, () -> pass.upload(download, 0, texture, whole, false));
                    assertThrows(IllegalArgumentException.class, () -> pass.download(texture, whole, upload, 0));
                }
                commands.cancel();
            }
        }

        @Test
        @DisplayName("clearing a texture that is not a colour target is refused")
        void clearNeedsAColourTarget() {
            try (var texture =
                    device.createTexture(SdlGpuTextureFormat.R8_UNORM, 4, 4, EnumSet.of(SdlGpuTextureUsage.SAMPLER))) {
                var commands = device.acquireCommandBuffer();
                assertThrows(IllegalArgumentException.class, () -> commands.clear(texture, 0, 0, 0, 1));
                commands.cancel();
            }
        }

        @Test
        @DisplayName("mapped memory stops working at unmap, rather than reading freed memory")
        void mappedMemoryIsScoped() {
            try (var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 16)) {
                var mapped = upload.map(false);
                assertThrows(IllegalStateException.class, () -> upload.map(false));
                mapped.put(0, (byte) 1);
                upload.unmap();
                assertFalse(upload.isMapped());
                assertThrows(IllegalStateException.class, () -> mapped.put(0, (byte) 2));
            }
        }

        @Test
        @DisplayName("a closed resource fails in Java, naming itself")
        void closedResourcesFailInJava() {
            var texture = device.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET);
            texture.close();
            texture.close();
            assertTrue(texture.isClosed());
            var commands = device.acquireCommandBuffer();
            var thrown = assertThrows(IllegalStateException.class, () -> commands.clear(texture, 0, 0, 0, 1));
            assertTrue(thrown.getMessage().contains("SdlGpuTexture"), thrown.getMessage());
            commands.cancel();
        }

        @Test
        @DisplayName("sizes and usages that cannot make a texture are refused before SDL is asked")
        void refusesEmptyTextures() {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(SdlGpuTextureFormat.R8_UNORM, 0, 4, TARGET));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(SdlGpuTextureFormat.R8_UNORM, 4, 4, Set.of()));
            assertThrows(
                    IllegalArgumentException.class, () -> device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 0));
        }
    }

    @Nested
    @DisplayName("the texture model")
    class TextureModel {

        @Test
        @DisplayName(
                "a layer is cleared through a view, a level is uploaded on its own, and the levels below are generated")
        void layersAndLevels() {
            try (var texture = device.createTexture(
                            SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, 2, 3, SdlGpuSampleCount.ONE, TARGET);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 4 * 4 * 4);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, 4 * 4 * 4 * 2)) {
                assertEquals(2, texture.layers());
                assertEquals(3, texture.mipLevels());
                assertEquals(2, texture.levelWidth(1));
                assertEquals(1, texture.levelHeight(2));
                var checker = new byte[4 * 4 * 4];
                for (var i = 0; i < 16; i++) {
                    var white = (i % 4 + i / 4) % 2 == 0;
                    checker[i * 4] = checker[i * 4 + 1] = checker[i * 4 + 2] = (byte) (white ? 0xFF : 0);
                    checker[i * 4 + 3] = (byte) 0xFF;
                }
                upload.map(true).put(0, checker);
                upload.unmap();
                var commands = device.acquireCommandBuffer();
                commands.beginRenderPass(new SdlGpuTextureView(texture, 0, 1), SdlGpuLoad.clear(0, 0, 1, 1))
                        .close();
                try (var pass = commands.beginCopyPass()) {
                    pass.upload(upload, 0, texture, 0, 0, SdlGpuRegion.of(texture), false);
                    pass.upload(upload, 0, texture, 2, 1, new SdlGpuRegion(0, 0, 1, 1), false);
                }
                commands.generateMipmaps(texture);
                try (var pass = commands.beginCopyPass()) {
                    pass.download(texture, 0, 1, new SdlGpuRegion(0, 0, 1, 1), download, 0);
                    pass.download(texture, 1, 0, new SdlGpuRegion(0, 0, 2, 2), download, 4);
                }
                try (var fence = commands.submitWithFence()) {
                    fence.await();
                }
                var bytes = download.map(false);
                assertEquals(255, Byte.toUnsignedInt(bytes.get(2)), "layer 1 is blue");
                assertEquals(0, Byte.toUnsignedInt(bytes.get(0)), "layer 1 is blue");
                for (var i = 0; i < 4; i++) {
                    assertEquals(127.5, Byte.toUnsignedInt(bytes.get(4 + i * 4)), 1, "level 1 texel " + i);
                }
                download.unmap();
            }
        }

        @Test
        @DisplayName("a pass with no colour target writes depth that downloads as floats")
        void depthOnlyPass() {
            var sampledDepth = EnumSet.of(SdlGpuTextureUsage.DEPTH_STENCIL_TARGET, SdlGpuTextureUsage.SAMPLER);
            try (var depth = device.createTexture(SdlGpuTextureFormat.D32_FLOAT, 4, 4, sampledDepth);
                    var download = device.createTransferBuffer(SdlGpuTransferUsage.DOWNLOAD, 4 * 4 * 4)) {
                var commands = device.acquireCommandBuffer();
                try (var pass = commands.beginRenderPass(SdlGpuDepthTarget.clear(depth, 0.5f))) {
                    assertTrue(pass.isDepthOnly());
                    assertEquals(4, pass.width());
                }
                try (var pass = commands.beginCopyPass()) {
                    pass.download(depth, SdlGpuRegion.of(depth), download, 0);
                }
                try (var fence = commands.submitWithFence()) {
                    fence.await();
                }
                assertEquals(0.5f, download.map(false).getFloat(0));
                download.unmap();
            }
        }

        @Test
        @DisplayName("a sampler reads mip levels and compares when its description says so")
        void samplerDescriptions() {
            try (var trilinear = device.createSampler(new SdlGpuSamplerDescription(
                            SdlGpuFilter.LINEAR,
                            SdlGpuAddressMode.CLAMP_TO_EDGE,
                            Optional.of(SdlGpuFilter.LINEAR),
                            Optional.empty()));
                    var shadow = device.createSampler(new SdlGpuSamplerDescription(
                            SdlGpuFilter.LINEAR,
                            SdlGpuAddressMode.CLAMP_TO_EDGE,
                            Optional.empty(),
                            Optional.of(SdlGpuCompareOp.LESS_OR_EQUAL)))) {
                assertFalse(trilinear.compares());
                assertTrue(shadow.compares());
                assertEquals(SdlGpuFilter.LINEAR, trilinear.filter());
            }
        }

        @Test
        @DisplayName(
                "refuses counts the size cannot hold, a multisampled texture that is sampled, and a level that is not there")
        void refusals() {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(SdlGpuTextureFormat.R8_UNORM, 4, 4, 1, 4, SdlGpuSampleCount.ONE, TARGET),
                    "4x4 has three levels");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(
                            SdlGpuTextureFormat.R8_UNORM, 4, 4, 0, 1, SdlGpuSampleCount.ONE, TARGET));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(
                            SdlGpuTextureFormat.R8_UNORM, 4, 4, 1, 1, SdlGpuSampleCount.FOUR, TARGET),
                    "sampled");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> device.createTexture(
                            SdlGpuTextureFormat.R8_UNORM,
                            4,
                            4,
                            2,
                            1,
                            SdlGpuSampleCount.FOUR,
                            EnumSet.of(SdlGpuTextureUsage.COLOR_TARGET)),
                    "layered");
            assertEquals(3, SdlGpuDevice.maxMipLevels(4, 4));
            assertEquals(1, SdlGpuDevice.maxMipLevels(1, 1));
            try (var texture = device.createTexture(SdlGpuTextureFormat.R8_UNORM, 4, 4, TARGET);
                    var upload = device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 16)) {
                assertThrows(IllegalArgumentException.class, () -> new SdlGpuTextureView(texture, 1, 0));
                assertThrows(IllegalArgumentException.class, () -> new SdlGpuTextureView(texture, 0, 1));
                var commands = device.acquireCommandBuffer();
                assertThrows(IllegalArgumentException.class, () -> commands.generateMipmaps(texture), "one level");
                try (var pass = commands.beginCopyPass()) {
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> pass.upload(upload, 0, texture, 1, 0, new SdlGpuRegion(0, 0, 1, 1), false));
                }
                commands.cancel();
            }
        }
    }

    @Nested
    @DisplayName("a compute pass")
    class Compute {

        @Test
        @DisplayName("refuses a write target not made for compute, binds nothing without a pipeline, and nests no pass")
        void refusals() {
            try (var plain = device.createBuffer(EnumSet.of(SdlGpuBufferUsage.VERTEX), 16);
                    var written = device.createBuffer(EnumSet.of(SdlGpuBufferUsage.COMPUTE_STORAGE_WRITE), 16)) {
                var commands = device.acquireCommandBuffer();
                assertThrows(
                        IllegalArgumentException.class, () -> commands.beginComputePass(List.of(plain), List.of()));
                try (var pass = commands.beginComputePass(List.of(written), List.of())) {
                    assertThrows(IllegalStateException.class, pass::bindStorageBuffers);
                    assertThrows(IllegalStateException.class, () -> pass.dispatch(1, 1, 1));
                    assertThrows(IllegalStateException.class, commands::beginCopyPass, "in a compute pass");
                    assertThrows(IllegalArgumentException.class, () -> pass.pushUniforms(-1, 1f));
                }
                commands.cancel();
            }
        }
    }

    @Nested
    @DisplayName("a second device")
    class SecondDevice {

        @Test
        @DisplayName("is the named driver when one is named, which is the name property working")
        void takesTheNamedDriver() {
            try (var named = SdlGpuDevice.create(SdlGpuDevice.Options.defaults().withDriver(device.driver()))) {
                assertEquals(device.driver(), named.driver());
            }
        }

        @Test
        @DisplayName("releases what is still open when it closes")
        void closingReleasesTheRest() {
            var second = SdlGpuDevice.create(SdlGpuDevice.Options.defaults());
            var texture = second.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET);
            var buffer = second.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, 64);
            buffer.map(false);
            assertEquals(2, second.openResources());
            second.close();
            assertTrue(second.isClosed());
            assertTrue(texture.isClosed());
            assertTrue(buffer.isClosed());
            assertFalse(buffer.isMapped());
            assertThrows(IllegalStateException.class, second::acquireCommandBuffer);
        }

        @Test
        @DisplayName("resources of one device are refused by another's commands")
        void resourcesStayWithTheirDevice() {
            try (var second = SdlGpuDevice.create(SdlGpuDevice.Options.defaults());
                    var texture = second.createTexture(SdlGpuTextureFormat.R8G8B8A8_UNORM, 4, 4, TARGET)) {
                var commands = device.acquireCommandBuffer();
                assertThrows(IllegalArgumentException.class, () -> commands.clear(texture, 0, 0, 0, 1));
                commands.cancel();
            }
        }

        @Test
        @DisplayName("is refused a driver that takes none of the formats asked for")
        void refusesFormatsNoDriverTakes() {
            var other = device.shaderFormats().contains(SdlGpuShaderFormat.MSL)
                    ? EnumSet.of(SdlGpuShaderFormat.DXIL)
                    : EnumSet.of(SdlGpuShaderFormat.METALLIB);
            var options = new SdlGpuDevice.Options(other, false, true, Optional.empty());
            assertThrows(dev.goldberry.natives.sdl.SdlException.class, () -> SdlGpuDevice.create(options));
        }
    }
}
