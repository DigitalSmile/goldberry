package dev.goldberry.natives.blend2d.style;

import dev.goldberry.natives.blend2d.BlendContext;
import dev.goldberry.natives.blend2d.enums.BlendEnum;

/// A transform Blend2D can apply to a context's user space — `BLTransformOp`.
///
/// `bl_context_apply_transform_op` takes the operation and a `const void*` whose
/// meaning depends on it: nothing for [#RESET], two doubles for [#TRANSLATE] and
/// [#SCALE]. That is a signature the compiler cannot check, so the operand shape
/// is documented per constant and applied in one place — [BlendContext].
///
/// Read more: [The native boundary](https://goldberry.dev/docs/overview/architecture.html#the-native-boundary).
public enum BlendTransformOp implements BlendEnum {

    /// Back to identity. Takes no operand.
    RESET(0, "BL_TRANSFORM_OP_RESET"),

    /// **Replace** the context's transform with the one given. A `BLMatrix2D` —
    /// six doubles, in the order `matrix(a, b, c, d, e, f)` writes them.
    ///
    /// Replace, not compose, and that is why this is the operation the painter
    /// uses. `bl_context_save` and `bl_context_restore` are on the export list —
    /// `BlendContext.save()` is what an application's own painter runs inside —
    /// but the frame path deliberately does not push and pop the transform with
    /// them: the stack is accumulated in Java, where hit testing
    /// can invert it, and each box says where it is rather than where it moved to.
    ASSIGN(1, "BL_TRANSFORM_OP_ASSIGN"),

    /// Offset by `[x, y]`. Two doubles.
    TRANSLATE(2, "BL_TRANSFORM_OP_TRANSLATE"),

    /// Scale by `[x, y]`. Two doubles.
    ///
    /// This is how the display scale reaches the rasterizer: scale the context
    /// once by the window's factor and everything afterwards is drawn in logical
    /// coordinates, with Blend2D deciding what a fractional edge does to the
    /// physical pixels underneath it.
    SCALE(3, "BL_TRANSFORM_OP_SCALE");

    private final int nativeValue;
    private final String nativeName;

    BlendTransformOp(int nativeValue, String nativeName) {
        this.nativeValue = nativeValue;
        this.nativeName = nativeName;
    }

    @Override
    public int nativeValue() {
        return nativeValue;
    }

    @Override
    public String nativeName() {
        return nativeName;
    }
}
