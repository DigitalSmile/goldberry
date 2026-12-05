package dev.goldberry.gpu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import dev.goldberry.gpu.composite.ApiAccess;
import dev.goldberry.gpu.render.mapped.InPlaceCopy;
import dev.goldberry.gpu.render.mapped.InPlaceGate;
import dev.goldberry.gpu.render.mapped.InPlaceProbe;
import dev.goldberry.gpu.render.staging.StagingBuffer;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.gpu.SdlGpuDevice;
import dev.goldberry.natives.sdl.gpu.SdlGpuTexture;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuTransferUsage;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuPipelineDescription;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuSamplerDescription;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuComputeCode;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuShaderCode;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuSampleCount;

/// The GPU: Metal on macOS, Direct3D 12 on Windows, Vulkan elsewhere. What
/// textures, buffers, samplers, shaders and pipelines are made on, and what
/// frames of commands are recorded for.
///
/// **Not made by an application.** There is one per process, owned by the
/// backend and created the first time a window or a GPU layer needs it, never
/// before the first frame; `canvas3d` hands its renderer the device, as a
/// composited window hands its layers. It is closed by its owner, and
/// everything made on it is released then, if it has not been already.
///
/// **One thread.** A device and everything made from it belong to the thread it
/// was handed out on, which in the toolkit is the UI thread. A call from any
/// other throws [WrongThreadException] before the driver is reached, as a
/// confined `Arena` does.
///
/// **Checked in Java.** A misuse the API can see -- a closed resource, another
/// device's, a draw with nothing bound, a region outside its texture -- throws
/// `IllegalArgumentException` or `IllegalStateException` at the call that made
/// it. What only the driver can refuse throws [GpuException].
///
/// Read more: [The renderer](https://goldberry.dev/docs/components/gpu.html#the-renderer),
/// and what creating the device costs under
/// [Starting fast](https://goldberry.dev/docs/performance/startup.html#the-gpu-device-at-the-first-frame).
public final class GpuDevice {

    // The compositor's way in, for a device it made and the textures layers
    // render into, which nothing outside the module may reach.
    static {
        ApiAccess.register(new ApiAccess() {
            @Override
            protected GpuDevice wrap(SdlGpuDevice device) {
                return GpuDevice.wrap(device);
            }

            @Override
            protected SdlGpuTexture unwrap(GpuTexture texture) {
                return texture.sdl(texture.device());
            }

            @Override
            protected SdlGpuDevice unwrap(GpuDevice device) {
                return device.sdl();
            }

            @Override
            protected InPlaceProbe.Decision decision(GpuDevice device) {
                return device.inPlace();
            }

            @Override
            protected void decide(GpuDevice device, InPlaceProbe.Decision decision) {
                device.inPlace = Objects.requireNonNull(decision, "decision");
            }

            @Override
            protected InPlaceCopy copy(CopyPass pass, GpuTexture destination) {
                Objects.requireNonNull(pass, "pass");
                Objects.requireNonNull(destination, "destination");
                var sdlPass = pass.sdl();
                var texture = destination.sdl(pass.device());
                var completion = pass.completion();
                return new InPlaceCopy(sdlPass, texture, completion::awaitIfSubmitted);
            }
        });
    }

    private final SdlGpuDevice sdl;
    private final Thread owner;
    private final Set<ShaderFormat> shaderFormats;
    private @Nullable StagingBuffer upload;
    private @Nullable GpuFeatures features;
    /// Whether rasters are painted in place here: the compositor's decision,
    /// or this device's own check, made the first time it is asked.
    private InPlaceProbe.@Nullable Decision inPlace;

    private GpuDevice(SdlGpuDevice sdl, Thread owner) {
        this.sdl = sdl;
        this.owner = owner;
        this.shaderFormats = Collections.unmodifiableSet(ShaderFormat.of(sdl.shaderFormats()));
    }

    /// The public face of `sdl`, confined to the calling thread. Its owner
    /// keeps closing `sdl`; this does not own it. The compositor's, through
    /// [ApiAccess], and the tests'.
    static GpuDevice wrap(SdlGpuDevice sdl) {
        return new GpuDevice(Objects.requireNonNull(sdl, "sdl"), Thread.currentThread());
    }

    /// The driver it runs on: `metal`, `vulkan` or `direct3d12`.
    public String driver() {
        return sdl.driver();
    }

    /// What the system says this device is: the adapter's and the driver's
    /// names and versions, for a settings screen, a crash report or a log.
    /// Free text that differs between drivers and releases; shown, never
    /// parsed.
    ///
    /// @throws GpuException when the driver has nothing to say
    public GpuAdapter adapter() {
        var adapter = call(sdl()::adapter);
        return new GpuAdapter(adapter.name(), adapter.driverName(), adapter.driverVersion(), adapter.driverInfo());
    }

    /// What it can do: sample counts, stencil and compressed formats, float
    /// targets, its adapter. Asked of the driver the first time, and kept, since
    /// none of it changes while the device lives.
    ///
    /// @throws GpuException when the driver will not describe itself
    public GpuFeatures features() {
        var known = features;
        if (known == null) {
            known = GpuFeatures.of(this);
            features = known;
        }
        return known;
    }

    /// Blocks until the GPU has finished every frame submitted to this device:
    /// before replacing every target at a resize, or before reading what a
    /// frame wrote without a [Readback].
    ///
    /// @throws GpuException when the driver fails
    public void waitForIdle() {
        run(sdl()::waitForIdle);
    }

    /// Whether [CopyPass#upload(GpuTexture, UploadBuffer, int, int)] copies
    /// padded rows in one go. Where it does not (Metal), padded rows are
    /// recorded one by one, and packed rows are what to stage.
    public boolean uploadsPaddedRows() {
        return sdl.uploadsPaddedRows();
    }

    /// The shader formats it takes. A [ShaderCode] needs one of them.
    public Set<ShaderFormat> shaderFormats() {
        return shaderFormats;
    }

    /// Whether its owner has closed it. Everything made on it is closed too.
    public boolean isClosed() {
        return sdl.isClosed();
    }

    /// Whether it can make a 2D texture of `format` for `usages`. The plain
    /// formats in [TextureFormat] are supported everywhere for the usages
    /// [TextureSpec] allows; this is for the cases in between, and for the
    /// block-compressed formats, which a device decodes one family of: BC on
    /// desktop GPUs, ASTC on Apple's and mobile ones.
    public boolean supports(TextureFormat format, Set<TextureUsage> usages) {
        return supports(TextureType.TWO_D, format, usages);
    }

    /// Whether it can make a texture of `type` and `format` for `usages`: a
    /// cube or a volume of a format it takes in 2D, in doubt.
    public boolean supports(TextureType type, TextureFormat format, Set<TextureUsage> usages) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(format, "format");
        return sdl().supports(type.sdl(), format.sdl(), TextureUsage.sdl(usages));
    }

    /// Whether it can make a texture of `format` with `samples` samples per
    /// texel, as [TextureSpec#withSamples] asks: always for 1, and as the
    /// driver says for 2, 4 and 8.
    ///
    /// Asked before a multisampled target is made, so that a count the device
    /// lacks is a choice rather than a failure when the texture is created.
    ///
    /// @throws IllegalArgumentException when `samples` is not 1, 2, 4 or 8
    public boolean supportsSamples(TextureFormat format, int samples) {
        Objects.requireNonNull(format, "format");
        return sdl().supportsSamples(format.sdl(), SdlGpuSampleCount.of(samples));
    }

    /// The most samples per texel it can make a texture of `format` with, at
    /// most `limit`: 1 when it can multisample `format` at no count up to it.
    ///
    /// What a renderer with an anti-aliasing setting asks for: the setting's
    /// count where the device has it, and the next one down where it does not.
    ///
    /// ```java
    /// var samples = device.maxSamples(TextureFormat.B8G8R8A8_UNORM, settings.msaa());
    /// ```
    ///
    /// @throws IllegalArgumentException when `limit` is not 1, 2, 4 or 8
    public int maxSamples(TextureFormat format, int limit) {
        Objects.requireNonNull(format, "format");
        var device = sdl();
        var highest = SdlGpuSampleCount.of(limit).samples();
        // Highest first; one sample is always supported, so the walk ends there.
        return List.of(SdlGpuSampleCount.values()).reversed().stream()
                .filter(count -> count.samples() <= highest && device.supportsSamples(format.sdl(), count))
                .findFirst()
                .orElseThrow()
                .samples();
    }

    /// Makes a texture.
    ///
    /// @throws GpuException when the driver refuses: out of memory, or a size
    ///                      past its limit
    public GpuTexture createTexture(TextureSpec spec) {
        var device = sdl();
        var texture = call(() -> device.createTexture(
                spec.type().sdl(),
                spec.format().sdl(),
                spec.width(),
                spec.height(),
                spec.type() == TextureType.THREE_D ? spec.depth() : spec.layers(),
                spec.mipLevels(),
                SdlGpuSampleCount.of(spec.samples()),
                TextureUsage.sdl(spec.usages())));
        return new GpuTexture(this, texture, spec);
    }

    /// Makes a buffer of `size` bytes for `usage`.
    ///
    /// @throws GpuException when the driver refuses
    public GpuBuffer createBuffer(BufferUsage usage, int size) {
        return createBuffer(EnumSet.of(usage), size);
    }

    /// Makes a buffer of `size` bytes for `usages`.
    ///
    /// @throws IllegalArgumentException when there is no usage, or the size is
    ///                                  not positive
    /// @throws GpuException             when the driver refuses
    public GpuBuffer createBuffer(Set<BufferUsage> usages, int size) {
        if (usages.isEmpty()) {
            throw new IllegalArgumentException("a buffer needs at least one usage");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("buffer of " + size + " bytes");
        }
        var device = sdl();
        var copy = Collections.unmodifiableSet(EnumSet.copyOf(usages));
        var buffer = call(() -> device.createBuffer(BufferUsage.sdl(copy), size));
        return new GpuBuffer(this, buffer, copy);
    }

    /// Makes `size` bytes of upload memory: what a producer on another thread
    /// fills and a copy pass uploads from without copying ([UploadBuffer]).
    ///
    /// @throws IllegalArgumentException when the size is not positive
    /// @throws GpuException             when the driver refuses
    public UploadBuffer createUploadBuffer(int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("upload buffer of " + size + " bytes");
        }
        var device = sdl();
        var buffer = call(() -> device.createTransferBuffer(SdlGpuTransferUsage.UPLOAD, size));
        return new UploadBuffer(this, buffer);
    }

    /// Makes a sampler.
    ///
    /// @throws GpuException when the driver refuses
    public GpuSampler createSampler(SamplerSpec spec) {
        var device = sdl();
        var description = new SdlGpuSamplerDescription(
                spec.filter().sdl(),
                spec.addressMode().sdl(),
                spec.mipFilter().map(Filter::sdl),
                spec.compare().map(CompareOp::sdl),
                spec.maxAnisotropy());
        var sampler = call(() -> device.createSampler(description));
        return new GpuSampler(this, sampler, spec);
    }

    /// Makes a shader from `code`, in the one of its formats this device takes.
    ///
    /// @throws IllegalArgumentException when it carries none of them; the
    ///                                  message names what is missing
    /// @throws GpuException             when the driver refuses the code
    public Shader createShader(ShaderCode code) {
        var device = sdl();
        var format = code.formatFor(shaderFormats)
                .orElseThrow(() -> new IllegalArgumentException(
                        this + " takes " + shaderFormats + ", and the shader has only " + code.formats()));
        var bytecode = Objects.requireNonNull(code.bytecode().get(format));
        var sdlCode = new SdlGpuShaderCode(
                code.stage().sdl(),
                format.sdl(),
                bytecode.codeUnsafe(),
                bytecode.entryPoint(),
                code.samplers(),
                code.uniformBuffers(),
                code.storageTextures(),
                code.storageBuffers());
        var shader = call(() -> device.createShader(sdlCode));
        return new Shader(this, shader, code, format);
    }

    /// Makes a compute pipeline from `code`, in the one of its formats this
    /// device takes.
    ///
    /// @throws IllegalArgumentException when it carries none of them; the
    ///                                  message names what is missing
    /// @throws GpuException             when the driver refuses the code
    public ComputePipeline createComputePipeline(ComputeCode code) {
        var device = sdl();
        var format = code.formatFor(shaderFormats)
                .orElseThrow(() -> new IllegalArgumentException(
                        this + " takes " + shaderFormats + ", and the compute shader has only " + code.formats()));
        var bytecode = Objects.requireNonNull(code.bytecode().get(format));
        var sdlCode = new SdlGpuComputeCode(
                format.sdl(),
                bytecode.codeUnsafe(),
                bytecode.entryPoint(),
                code.samplers(),
                code.readOnlyStorageTextures(),
                code.readOnlyStorageBuffers(),
                code.readWriteStorageTextures(),
                code.readWriteStorageBuffers(),
                code.uniformBuffers(),
                code.threadsX(),
                code.threadsY(),
                code.threadsZ());
        var pipeline = call(() -> device.createComputePipeline(sdlCode));
        return new ComputePipeline(this, pipeline, code, format);
    }

    /// Makes a graphics pipeline.
    ///
    /// @throws IllegalArgumentException when its shaders are another device's
    /// @throws IllegalStateException    when one of them is closed
    /// @throws GpuException             when the driver refuses: shaders that do
    ///                                  not link, or vertex inputs the vertex
    ///                                  shader does not declare
    public GraphicsPipeline createPipeline(PipelineSpec spec) {
        var device = sdl();
        var buffers = new ArrayList<SdlGpuPipelineDescription.VertexBuffer>();
        var attributes = new ArrayList<SdlGpuPipelineDescription.VertexAttribute>();
        for (var layout : spec.vertexBuffers()) {
            buffers.add(new SdlGpuPipelineDescription.VertexBuffer(
                    layout.slot(), layout.stride(), layout.rate().sdl()));
            for (var attribute : layout.attributes()) {
                attributes.add(new SdlGpuPipelineDescription.VertexAttribute(
                        attribute.location(), layout.slot(), attribute.format().sdl(), attribute.offset()));
            }
        }
        var description = new SdlGpuPipelineDescription(
                spec.vertexShader().sdl(this),
                spec.fragmentShader().sdl(this),
                spec.targetFormat().map(TextureFormat::sdl),
                spec.blend().sdl(),
                spec.primitiveType().sdl(),
                spec.cullMode().sdl(),
                spec.frontFace().sdl(),
                buffers,
                attributes,
                spec.depthTest()
                        .map(test -> new SdlGpuPipelineDescription.DepthTest(
                                test.format().sdl(), test.compare().sdl(), test.write())),
                SdlGpuSampleCount.of(spec.samples()),
                spec.stencilTest().map(StencilTest::sdl));
        var pipeline = call(() -> device.createGraphicsPipeline(description));
        return new GraphicsPipeline(this, pipeline, spec);
    }

    /// Begins a frame: one command buffer, recorded into and then submitted
    /// with [GpuFrame#submit] or discarded with [GpuFrame#close].
    ///
    /// @throws GpuException when the driver has no command buffer to give
    public GpuFrame beginFrame() {
        var device = sdl();
        return new GpuFrame(this, call(device::acquireCommandBuffer));
    }

    @Override
    public String toString() {
        return "GpuDevice[" + sdl.driver() + (sdl.isClosed() ? ", closed]" : "]");
    }

    /// Checks the caller is on the device's thread.
    ///
    /// @throws WrongThreadException when it is not
    void requireThread() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException(this + " belongs to thread " + owner.getName() + ", and was used from "
                    + Thread.currentThread().getName());
        }
    }

    /// The SDL device, checked open and on its thread.
    SdlGpuDevice sdl() {
        requireThread();
        if (sdl.isClosed()) {
            throw new IllegalStateException(this + " is closed");
        }
        return sdl;
    }

    /// Whether rasters are painted in place on this device, decided the first
    /// time it is asked unless the compositor said already.
    InPlaceProbe.Decision inPlace() {
        var current = inPlace;
        if (current == null) {
            current = InPlaceProbe.decide(sdl(), InPlaceProbe.Mode.fromProperty(), InPlaceGate.DEFAULT);
            inPlace = current;
        }
        return current;
    }

    /// The staging memory uploads pass through, made the first time one does.
    StagingBuffer upload() {
        var current = upload;
        if (current == null) {
            current = new StagingBuffer(sdl());
            upload = current;
        }
        return current;
    }

    /// Runs `call`, turning the driver's refusal into a [GpuException].
    static <T> T call(Supplier<T> call) {
        try {
            return call.get();
        } catch (SdlException e) {
            throw GpuException.of(e);
        }
    }

    /// Runs `call`, turning the driver's refusal into a [GpuException].
    static void run(Runnable call) {
        try {
            call.run();
        } catch (SdlException e) {
            throw GpuException.of(e);
        }
    }
}
