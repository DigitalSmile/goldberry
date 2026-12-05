package dev.goldberry.natives.layout;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.natives.blend2d.enums.BlendEnum;
import dev.goldberry.natives.harfbuzz.enums.HarfBuzzEnum;
import dev.goldberry.natives.md4c.enums.Md4cEnum;
import dev.goldberry.natives.platform.NativeCapability;
import dev.goldberry.natives.sdl.SdlSubsystem;
import dev.goldberry.natives.sdl.camera.format.SdlCameraPermission;
import dev.goldberry.natives.sdl.camera.format.SdlCameraPixelFormat;
import dev.goldberry.natives.sdl.camera.format.SdlCameraPosition;
import dev.goldberry.natives.sdl.desktop.SdlPowerState;
import dev.goldberry.natives.sdl.desktop.SdlSystemCursor;
import dev.goldberry.natives.sdl.desktop.SdlSystemTheme;
import dev.goldberry.natives.sdl.desktop.SdlTrayEntryFlag;
import dev.goldberry.natives.sdl.event.SdlEventType;
import dev.goldberry.natives.sdl.event.SdlWheelDirection;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuBufferUsage;
import dev.goldberry.natives.sdl.gpu.buffer.SdlGpuTransferUsage;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuPipelineCalls;
import dev.goldberry.natives.sdl.gpu.calls.SdlGpuSwapchainCalls;
import dev.goldberry.natives.sdl.gpu.command.calls.SdlGpuCommandCalls;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuCompareOp;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuCullMode;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuFrontFace;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuPrimitiveType;
import dev.goldberry.natives.sdl.gpu.pipeline.SdlGpuStencilOp;
import dev.goldberry.natives.sdl.gpu.presentation.SdlGpuSwapchainComposition;
import dev.goldberry.natives.sdl.gpu.sampler.SdlGpuAddressMode;
import dev.goldberry.natives.sdl.gpu.shader.SdlGpuShaderFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuSampleCount;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureFormat;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureType;
import dev.goldberry.natives.sdl.gpu.texture.SdlGpuTextureUsage;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuIndexSize;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuVertexFormat;
import dev.goldberry.natives.sdl.gpu.vertex.SdlGpuVertexInputRate;
import dev.goldberry.natives.sdl.log.SdlLogCategory;
import dev.goldberry.natives.sdl.log.SdlLogPriority;
import dev.goldberry.natives.sdl.media.calls.SdlAudioCalls;
import dev.goldberry.natives.sdl.window.SdlPixelFormat;
import dev.goldberry.natives.sdl.window.SdlWindowFlag;
import dev.goldberry.natives.webp.calls.WebpCalls;
import dev.goldberry.natives.yoga.style.YogaEnum;

/// The registry of C constants the Java side hard-codes.
///
/// Every entry is checked against the compiled library by [LayoutVerifier], the
/// same way [Layouts] entries are. **A constant used in a binding belongs here,
/// and its C expression belongs in `goldberry_shim.c`.**
///
/// Read more:
/// [Repository layout](https://goldberry.dev/docs/contributing/repository.html#the-export-list-and-the-layout-probe).
public final class NativeConstants {

    private NativeConstants() {}

    /// Every constant that must agree with the compiled library.
    public static List<NativeConstant> registry() {
        var constants = new ArrayList<NativeConstant>();
        for (var event : SdlEventType.values()) {
            constants.add(new NativeConstant(event.nativeName(), event.value()));
        }
        for (var flag : SdlWindowFlag.values()) {
            constants.add(new NativeConstant(flag.nativeName(), flag.bit()));
        }
        for (var format : SdlPixelFormat.values()) {
            constants.add(new NativeConstant(format.nativeName(), format.value()));
        }
        for (var direction : SdlWheelDirection.values()) {
            constants.add(new NativeConstant(direction.nativeName(), direction.value()));
        }
        // Ordinals in an enum SDL has already inserted into the middle of once.
        for (var cursor : SdlSystemCursor.values()) {
            constants.add(new NativeConstant(cursor.nativeName(), cursor.value()));
        }
        // The desktop's light-or-dark setting, whose three values are ordinals in
        // a C enum and whose wrong reading starts an application in the wrong
        // theme with no error anywhere.
        for (var theme : SdlSystemTheme.values()) {
            constants.add(new NativeConstant(theme.nativeName(), theme.value()));
        }
        // Where the power comes from. Ordinals with -1 for an error, which the
        // shim's uint32 row carries as 0xFFFFFFFF; a wrong reading would call a
        // laptop on battery plugged in, and nothing would ever say so.
        for (var power : SdlPowerState.values()) {
            constants.add(new NativeConstant(power.nativeName(), Integer.toUnsignedLong(power.value())));
        }
        // What this build of the platform layer can actually do. Bits of
        // libgoldberry's own, not an upstream's, and here for the same reason as
        // everything else: the Java enum hard-codes each one, and a bit that
        // disagrees reports the wrong capability rather than failing.
        for (var capability : NativeCapability.values()) {
            constants.add(new NativeConstant(capability.nativeName(), capability.bit()));
        }
        // Tray entry kinds and their two optional bits, one of which is
        // 0x80000000 and is therefore the one a hand-copied `int` gets wrong.
        for (var flag : SdlTrayEntryFlag.values()) {
            constants.add(new NativeConstant(flag.nativeName(), flag.bit()));
        }
        // Every enumerator of every Yoga enum the bindings model. The list comes
        // from the sealed interface rather than from here, so an enum added to
        // the bindings is checked without this method being touched.
        for (var value : YogaEnum.all()) {
            constants.add(new NativeConstant(value.nativeName(), value.nativeValue()));
        }
        // Blend2D, by the same route and for the same reason.
        for (var value : BlendEnum.all()) {
            constants.add(new NativeConstant(value.nativeName(), value.nativeValue()));
        }
        // And HarfBuzz, whose direction values have gaps in them -- which is
        // exactly the sort of thing that is wrong until something checks.
        for (var value : HarfBuzzEnum.all()) {
            constants.add(new NativeConstant(value.nativeName(), value.nativeValue()));
        }
        // And md4c, whose enums have gained values in the middle before now -- a
        // block type off by one renders a heading as a block quote.
        for (var value : Md4cEnum.all()) {
            constants.add(new NativeConstant(value.nativeName(), value.nativeValue()));
        }
        // The subsystems `SDL_Init` takes. A mask rather than an enumeration, so
        // every bit is hard-coded on the Java side, and a wrong one asks SDL for
        // a subsystem that does not exist: `SDL_Init` returns true having started
        // nothing, and the failure surfaces as a window that never appears.
        for (var subsystem : SdlSubsystem.values()) {
            constants.add(new NativeConstant(subsystem.nativeName(), subsystem.bit()));
        }
        // SDL's own log priorities and categories, which the log bridge turns into
        // an SLF4J level and a logger name. Ordinals, and the priorities are the
        // kind SDL has already renumbered: `SDL_LOG_PRIORITY_TRACE` went in at
        // 1, below `VERBOSE`, and everything above it moved. A Java enum that
        // predates the insertion reports every message one rung too loud and
        // nothing anywhere says so.
        for (var priority : SdlLogPriority.values()) {
            constants.add(new NativeConstant(priority.nativeName(), priority.value()));
        }
        for (var category : SdlLogCategory.values()) {
            constants.add(new NativeConstant(category.nativeName(), category.value()));
        }
        // Not an enumerator but a version number, and one that travels on every
        // call to libwebp's two `…Internal` entry points. A pinned libwebp that
        // bumps it refuses every animation, and a refusal is indistinguishable
        // from "these bytes are not one".
        constants.add(new NativeConstant("WEBP_DEMUX_ABI_VERSION", WebpCalls.DEMUX_ABI_VERSION));
        // The sample format and device goldberry-media opens its audio stream with.
        // The device is 0xFFFFFFFF, which is the one a signed `int` gets wrong.
        constants.add(new NativeConstant("SDL_AUDIO_F32", SdlAudioCalls.SDL_AUDIO_F32));
        constants.add(new NativeConstant(
                "SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK",
                Integer.toUnsignedLong(SdlAudioCalls.SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK)));
        // goldberry-mic's default device, 0xFFFFFFFE: one below playback's, and
        // the same trap for a signed `int`.
        constants.add(new NativeConstant(
                "SDL_AUDIO_DEVICE_DEFAULT_RECORDING",
                Integer.toUnsignedLong(SdlAudioCalls.SDL_AUDIO_DEVICE_DEFAULT_RECORDING)));
        // goldberry-camera's enums: positions and permission states are ordinals
        // (the denied state is -1, which the shim's uint32 row carries as
        // 0xFFFFFFFF), and the pixel formats are FourCCs a typo turns into a
        // format no camera offers.
        for (var position : SdlCameraPosition.values()) {
            constants.add(new NativeConstant(position.nativeName(), position.value()));
        }
        for (var permission : SdlCameraPermission.values()) {
            constants.add(new NativeConstant(permission.nativeName(), Integer.toUnsignedLong(permission.value())));
        }
        for (var format : SdlCameraPixelFormat.values()) {
            constants.add(new NativeConstant(format.nativeName(), Integer.toUnsignedLong(format.value())));
        }
        // SDL_GPU's enumerators and bits. The
        // texture formats are positions in a list of more than a hundred that
        // SDL keeps adding to, which is exactly what a hand-copied value gets
        // wrong without a word.
        for (var format : SdlGpuTextureFormat.values()) {
            constants.add(new NativeConstant(format.nativeName(), format.value()));
        }
        for (var format : SdlGpuShaderFormat.values()) {
            constants.add(new NativeConstant(format.nativeName(), format.bit()));
        }
        for (var usage : SdlGpuTextureUsage.values()) {
            constants.add(new NativeConstant(usage.nativeName(), usage.bit()));
        }
        for (var usage : SdlGpuTransferUsage.values()) {
            constants.add(new NativeConstant(usage.nativeName(), usage.value()));
        }
        for (var type : SdlGpuTextureType.values()) {
            constants.add(new NativeConstant(type.nativeName(), type.value()));
        }
        for (var count : SdlGpuSampleCount.values()) {
            constants.add(new NativeConstant(count.nativeName(), count.value()));
        }
        constants.add(new NativeConstant("SDL_GPU_LOADOP_LOAD", SdlGpuCommandCalls.LOADOP_LOAD));
        constants.add(new NativeConstant("SDL_GPU_LOADOP_CLEAR", SdlGpuCommandCalls.LOADOP_CLEAR));
        constants.add(new NativeConstant("SDL_GPU_LOADOP_DONT_CARE", SdlGpuCommandCalls.LOADOP_DONT_CARE));
        constants.add(new NativeConstant("SDL_GPU_STOREOP_STORE", SdlGpuCommandCalls.STOREOP_STORE));
        constants.add(new NativeConstant("SDL_GPU_STOREOP_DONT_CARE", SdlGpuCommandCalls.STOREOP_DONT_CARE));
        constants.add(new NativeConstant("SDL_GPU_STOREOP_RESOLVE", SdlGpuCommandCalls.STOREOP_RESOLVE));
        constants.add(
                new NativeConstant("SDL_GPU_STOREOP_RESOLVE_AND_STORE", SdlGpuCommandCalls.STOREOP_RESOLVE_AND_STORE));
        constants.add(new NativeConstant("SDL_GPU_FILTER_NEAREST", SdlGpuCommandCalls.FILTER_NEAREST));
        constants.add(new NativeConstant("SDL_GPU_FILTER_LINEAR", SdlGpuCommandCalls.FILTER_LINEAR));
        constants.add(new NativeConstant("SDL_FLIP_NONE", SdlGpuCommandCalls.FLIP_NONE));
        constants.add(new NativeConstant("SDL_GPU_PRESENTMODE_VSYNC", SdlGpuSwapchainCalls.PRESENTMODE_VSYNC));
        constants.add(new NativeConstant("SDL_GPU_PRESENTMODE_IMMEDIATE", SdlGpuSwapchainCalls.PRESENTMODE_IMMEDIATE));
        constants.add(new NativeConstant("SDL_GPU_PRESENTMODE_MAILBOX", SdlGpuSwapchainCalls.PRESENTMODE_MAILBOX));
        constants.add(new NativeConstant("SDL_GPU_SHADERSTAGE_VERTEX", SdlGpuPipelineCalls.SHADERSTAGE_VERTEX));
        constants.add(new NativeConstant("SDL_GPU_SHADERSTAGE_FRAGMENT", SdlGpuPipelineCalls.SHADERSTAGE_FRAGMENT));
        constants.add(
                new NativeConstant("SDL_GPU_SAMPLERMIPMAPMODE_NEAREST", SdlGpuPipelineCalls.SAMPLERMIPMAPMODE_NEAREST));
        constants.add(
                new NativeConstant("SDL_GPU_SAMPLERMIPMAPMODE_LINEAR", SdlGpuPipelineCalls.SAMPLERMIPMAPMODE_LINEAR));
        constants.add(new NativeConstant("SDL_GPU_FILLMODE_FILL", SdlGpuPipelineCalls.FILLMODE_FILL));
        constants.add(new NativeConstant("SDL_GPU_BLENDFACTOR_ZERO", SdlGpuPipelineCalls.BLENDFACTOR_ZERO));
        constants.add(new NativeConstant("SDL_GPU_BLENDFACTOR_ONE", SdlGpuPipelineCalls.BLENDFACTOR_ONE));
        constants.add(new NativeConstant(
                "SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA", SdlGpuPipelineCalls.BLENDFACTOR_ONE_MINUS_SRC_ALPHA));
        constants.add(new NativeConstant("SDL_GPU_BLENDOP_ADD", SdlGpuPipelineCalls.BLENDOP_ADD));
        constants.add(new NativeConstant("SDL_GPU_COLORCOMPONENT_RGBA", SdlGpuPipelineCalls.COLORCOMPONENT_RGBA));
        // What the public API's pipeline, sampler and buffer specs map onto.
        for (var mode : SdlGpuAddressMode.values()) {
            constants.add(new NativeConstant(mode.nativeName(), mode.value()));
        }
        for (var type : SdlGpuPrimitiveType.values()) {
            constants.add(new NativeConstant(type.nativeName(), type.value()));
        }
        for (var mode : SdlGpuCullMode.values()) {
            constants.add(new NativeConstant(mode.nativeName(), mode.value()));
        }
        for (var face : SdlGpuFrontFace.values()) {
            constants.add(new NativeConstant(face.nativeName(), face.value()));
        }
        for (var op : SdlGpuCompareOp.values()) {
            constants.add(new NativeConstant(op.nativeName(), op.value()));
        }
        for (var format : SdlGpuVertexFormat.values()) {
            constants.add(new NativeConstant(format.nativeName(), format.value()));
        }
        for (var rate : SdlGpuVertexInputRate.values()) {
            constants.add(new NativeConstant(rate.nativeName(), rate.value()));
        }
        for (var size : SdlGpuIndexSize.values()) {
            constants.add(new NativeConstant(size.nativeName(), size.value()));
        }
        for (var usage : SdlGpuBufferUsage.values()) {
            constants.add(new NativeConstant(usage.nativeName(), usage.bit()));
        }
        // ABI 26: the stencil test, constant blending and the compositions a
        // window may present in.
        for (var op : SdlGpuStencilOp.values()) {
            constants.add(new NativeConstant(op.nativeName(), op.value()));
        }
        for (var composition : SdlGpuSwapchainComposition.values()) {
            constants.add(new NativeConstant(composition.nativeName(), composition.value()));
        }
        constants.add(new NativeConstant(
                "SDL_GPU_BLENDFACTOR_CONSTANT_COLOR", SdlGpuPipelineCalls.BLENDFACTOR_CONSTANT_COLOR));
        constants.add(new NativeConstant(
                "SDL_GPU_BLENDFACTOR_ONE_MINUS_CONSTANT_COLOR",
                SdlGpuPipelineCalls.BLENDFACTOR_ONE_MINUS_CONSTANT_COLOR));
        return List.copyOf(constants);
    }
}
