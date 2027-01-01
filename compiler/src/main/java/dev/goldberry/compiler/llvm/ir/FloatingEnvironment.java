package dev.goldberry.compiler.llvm.ir;

import java.lang.foreign.MemorySegment;

/// Brackets a generated Java call with the target's round-to-nearest, gradual-underflow mode.
///
/// @hidden
public final class FloatingEnvironment {
    private FloatingEnvironment() {}

    public static MemorySegment call(Llvm llvm, MemorySegment entry, MemorySegment body, MemorySegment... arguments) {
        // Inlining permits ordinary floating operations to move across a mode change.
        llvm.attribute(entry, "strictfp");
        llvm.attribute(body, "noinline");
        if (llvm.x86) {
            // LLVM 21 saves 28 bytes of x87 state followed by MXCSR. Keep all x87 stack tags empty.
            var defaults = llvm.wideConstant(0x037f, 0xffff, 0, 0x1f80L << 32);
            var saved = llvm.intrinsic("llvm.get.fpenv.i256", llvm.typeOf(defaults));
            llvm.intrinsic("llvm.set.fpenv.i256", llvm.voidType, defaults);
            var result = llvm.call(body, arguments);
            llvm.intrinsic("llvm.set.fpenv.i256", llvm.voidType, saved);
            return result;
        }
        var control = llvm.intrinsic("llvm.aarch64.get.fpcr", llvm.i64);
        var status = llvm.intrinsic("llvm.aarch64.get.fpsr", llvm.i64);
        llvm.intrinsic("llvm.aarch64.set.fpcr", llvm.voidType, llvm.zero(llvm.i64));
        llvm.intrinsic("llvm.aarch64.set.fpsr", llvm.voidType, llvm.zero(llvm.i64));
        var result = llvm.call(body, arguments);
        llvm.intrinsic("llvm.aarch64.set.fpsr", llvm.voidType, status);
        llvm.intrinsic("llvm.aarch64.set.fpcr", llvm.voidType, control);
        return result;
    }
}
