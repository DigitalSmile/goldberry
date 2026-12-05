package dev.goldberry.natives.blend2d;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.blend2d.BlendScaledImage;
import dev.goldberry.natives.blend2d.calls.ImageCalls;
import dev.goldberry.natives.blend2d.enums.BlendDataAccess;
import dev.goldberry.natives.blend2d.enums.BlendFormat;
import dev.goldberry.natives.blend2d.enums.BlendImageScaleFilter;
import dev.goldberry.natives.blend2d.error.BlendException;
import dev.goldberry.natives.layout.Layouts;

/// Blend2D's image calls, behind [BlendImage].
///
/// Package-private, like every binding class here: [BlendImage] owns the
/// handle and is the only way in, so nothing can reach `bl_image_destroy`
/// without the wrapper that knows whether the image is still alive.
final class Blend2dImage {

    private static final long IMAGE_DATA_PIXELS = Layouts.BL_IMAGE_DATA.offsetOf("pixel_data");

    private static final long IMAGE_DATA_STRIDE = Layouts.BL_IMAGE_DATA.offsetOf("stride");

    private static final long IMAGE_DATA_FORMAT = Layouts.BL_IMAGE_DATA.offsetOf("format");

    /// `BLImageData.size` is a nested `BLSizeI`, so its two ints are at the
    /// struct's offset and four bytes past it. Read through the layout rather
    /// than assumed, for the reason every other offset here is.
    private static final long IMAGE_DATA_WIDTH = Layouts.BL_IMAGE_DATA.offsetOf("size");

    private static final long IMAGE_DATA_HEIGHT = IMAGE_DATA_WIDTH + Integer.BYTES;

    private static final long SIZE_I_W = Layouts.BL_SIZE_I.offsetOf("w");

    private static final long SIZE_I_H = Layouts.BL_SIZE_I.offsetOf("h");

    private static final class Holder {
        private static final Blend2dImage INSTANCE =
                new Blend2dImage(NativeLibrary.get().lookup());
    }

    private final ImageCalls calls;

    private Blend2dImage(SymbolLookup lookup) {
        this.calls = ImageCalls.bind(lookup);
    }

    static Blend2dImage get() {
        return Holder.INSTANCE;
    }

    /// Initialises `image` as a view over pixels Blend2D does not own.
    ///
    /// The destroy callback and its user data are both NULL: the buffer's
    /// lifetime is Java's, and telling Blend2D to free it would be handing it
    /// memory it did not allocate.
    /// `BLResult bl_image_init_as_from_data(BLImageCore*, int w, int h, BLFormat,`
    /// `void* pixel_data, intptr_t stride, BLDataAccessFlags,`
    /// `BLDestroyExternalDataFunc, void* user_data)`
    ///
    /// `intptr_t` is 8 bytes on every target here — the "pointer" scalar row is
    /// what says so. It is signed: a negative stride means the image starts at
    /// the bottom-left, which Goldberry never produces but must not silently
    /// reinterpret.
    void imageInitFromData(
            MemorySegment image, int width, int height, BlendFormat format, MemorySegment pixels, long stride) {

        int result;
        result = calls.imageInitAsFromData()
                .call(
                        image,
                        width,
                        height,
                        format.nativeValue(),
                        pixels,
                        stride,
                        BlendDataAccess.READ_WRITE.nativeValue(),
                        MemorySegment.NULL,
                        MemorySegment.NULL);
        check("bl_image_init_as_from_data", result);
    }

    void imageDestroy(MemorySegment image) {
        check("bl_image_destroy", calls.imageDestroy().call(image));
    }

    /// Initialises `image` as an empty one, owning nothing.
    ///
    /// `BLResult bl_image_init(BLImageCore*)`
    void imageInit(MemorySegment image) {
        check("bl_image_init", calls.imageInit().call(image));
    }

    /// Decodes `data` into `image`, which Blend2D resizes and allocates for.
    ///
    /// `BLResult bl_image_read_from_data(BLImageCore*, const void*, size_t,`
    /// `const BLArrayCore* codecs)`
    ///
    /// NULL codecs, which Blend2D reads as "the built-in ones" — this library is
    /// compiled with the PNG, JPEG and QOI codecs in it, so no codec object has
    /// to be constructed and no `bl_image_codec_*` symbol is bound.
    void imageReadFromData(MemorySegment image, MemorySegment data, long size) {
        check("bl_image_read_from_data", calls.imageReadFromData().call(image, data, size, MemorySegment.NULL));
    }

    /// Converts `image` to `format`, in place.
    ///
    /// `BLResult bl_image_convert(BLImageCore*, BLFormat)`
    void imageConvert(MemorySegment image, BlendFormat format) {
        check("bl_image_convert", calls.imageConvert().call(image, format.nativeValue()));
    }

    /// Resamples `source` into `destination` at `width` × `height`.
    ///
    /// `BLResult bl_image_scale(BLImageCore* dst, const BLImageCore* src,`
    /// `const BLSizeI* size, BLImageScaleFilter filter)`
    ///
    /// `destination` must already be initialised — Blend2D resizes and allocates
    /// for it, which makes this the second call in this class that asks Blend2D
    /// for pixels after the decoder, and the second that hands them back on the
    /// call that made them ([BlendScaledImage]).
    ///
    /// The `BLSizeI` is built in a confined arena per call. That is eight bytes
    /// and an arena for something Blend2D reads and does not keep, and it is
    /// affordable here for the reason it is not on the frame path: a resample is
    /// an operation an application asks for, not one that happens sixty times a
    /// second.
    void imageScale(MemorySegment destination, MemorySegment source, int width, int height, BlendImageScaleFilter f) {
        try (var arena = Arena.ofConfined()) {
            var size = arena.allocate(Layouts.BL_SIZE_I.layout());
            size.set(ValueLayout.JAVA_INT, SIZE_I_W, width);
            size.set(ValueLayout.JAVA_INT, SIZE_I_H, height);
            check("bl_image_scale", calls.imageScale().call(destination, source, size, f.nativeValue()));
        }
    }

    /// Copies `image`'s pixels into `destination`, row by row.
    ///
    /// **Where the decode stops being Blend2D's.** The segment built here is the
    /// only one in this module that points at memory Blend2D allocated, it is
    /// reinterpreted to exactly the rows the image says it has, and it does not
    /// leave this method — the module's rule is that a segment never leaves it,
    /// and the narrower rule this keeps is that it never leaves the call.
    ///
    /// Row by row rather than in one `copy`, because the two strides need not
    /// agree: Blend2D pads a row to its own alignment and the destination is
    /// whatever the caller allocated.
    ///
    /// @param destination a direct buffer, at least `stride * (height - 1) + width * 4` bytes
    /// @param destinationStride bytes per row in `destination`
    // Restricted: `bl_image_get_data` reports an address and carries no extent,
    // so the pointer has to be resized before anything can be read through it.
    // The extent given is the one the image itself just stated -- its stride
    // times one row short of its height, plus a row -- which is exactly the
    // region Blend2D allocated and nothing more.
    @SuppressWarnings("restricted")
    void copyPixels(MemorySegment image, ByteBuffer destination, int destinationStride) {
        copyPixels(image, destination, destinationStride, false);
    }

    /// [#copyPixels(MemorySegment, ByteBuffer, int)], with red and blue swapped
    /// on the way when `swapRedAndBlue` is set: premultiplied RGBA rather than
    /// BGRA, in the same single pass.
    ///
    /// The swap runs over one row at a time in an `int[]` this call allocates
    /// once: two bulk copies and a loop over an array, which the compiler turns
    /// into vector instructions, where a loop over the segments would not be.
    @SuppressWarnings("restricted")
    void copyPixels(MemorySegment image, ByteBuffer destination, int destinationStride, boolean swapRedAndBlue) {
        var data = imageData(image);
        var rowBytes = Math.multiplyExact(data.width(), 4);
        var source = MemorySegment.ofAddress(data.pixels())
                .reinterpret(Math.addExact(Math.multiplyExact(data.stride(), data.height() - 1L), rowBytes));
        var into = MemorySegment.ofBuffer(destination);
        if (!swapRedAndBlue) {
            for (var y = 0; y < data.height(); y++) {
                MemorySegment.copy(source, y * data.stride(), into, (long) y * destinationStride, rowBytes);
            }
            return;
        }
        var row = new int[data.width()];
        for (var y = 0; y < data.height(); y++) {
            MemorySegment.copy(source, PIXEL, y * data.stride(), row, 0, row.length);
            swapRedAndBlue(row);
            MemorySegment.copy(row, 0, into, PIXEL, (long) y * destinationStride, row.length);
        }
    }

    /// A pixel as memory holds it: four bytes in the platform's order, read
    /// wherever a row starts.
    private static final ValueLayout.OfInt PIXEL = ValueLayout.JAVA_INT_UNALIGNED;

    /// Swaps the first and third byte of every pixel, whichever byte order the
    /// platform has: `B G R A` becomes `R G B A`.
    ///
    /// On a little-endian platform, the only kind this module runs on, the
    /// pixel reads as `0xAARRGGBB`, so the swap moves bits 0-7 and 16-23 and
    /// leaves the green and alpha bytes where they are.
    static void swapRedAndBlue(int[] row) {
        for (var i = 0; i < row.length; i++) {
            var pixel = row[i];
            row[i] = (pixel & 0xFF00FF00) | ((pixel >>> 16) & 0xFF) | ((pixel & 0xFF) << 16);
        }
    }

    /// Reads back where Blend2D thinks the pixels are.
    ///
    /// Used by the tests rather than by the paint path: it is how "the image
    /// really is a view over the buffer we passed" becomes an assertion about
    /// an address rather than a claim in a comment.
    ImageData imageData(MemorySegment image) {
        try (var arena = Arena.ofConfined()) {
            var data = arena.allocate(Layouts.BL_IMAGE_DATA.layout());
            check("bl_image_get_data", calls.imageGetData().call(image, data));
            return new ImageData(
                    data.get(ValueLayout.ADDRESS, IMAGE_DATA_PIXELS).address(),
                    data.get(ValueLayout.JAVA_LONG, IMAGE_DATA_STRIDE),
                    data.get(ValueLayout.JAVA_INT, IMAGE_DATA_WIDTH),
                    data.get(ValueLayout.JAVA_INT, IMAGE_DATA_HEIGHT),
                    BlendFormat.of(data.get(ValueLayout.JAVA_INT, IMAGE_DATA_FORMAT)));
        }
    }

    /// What `bl_image_get_data` reported. Addresses as `long`, because a raw
    /// [MemorySegment] may not leave this module and a test only needs to
    /// compare the number.
    ///
    /// The size is read back rather than remembered because of the decode: a
    /// [BlendImage] over a borrowed buffer was told how big it is, and an image
    /// `bl_image_read_from_data` filled in was not.
    record ImageData(long pixels, long stride, int width, int height, BlendFormat format) {}

    /// A `BLResult` that is not `BL_SUCCESS` is the call reporting a problem, not
    /// the crossing failing -- so it is raised as a [BlendException] naming the
    /// operation, and not as the [IllegalStateException] a holder raises.
    private static void check(String operation, int result) {
        if (result != 0) {
            throw new BlendException(operation, result);
        }
    }
}
