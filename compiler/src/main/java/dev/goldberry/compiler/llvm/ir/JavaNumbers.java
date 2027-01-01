package dev.goldberry.compiler.llvm.ir;

import java.lang.foreign.MemorySegment;
import java.util.function.IntConsumer;

import com.ibm.wala.shrike.shrikeBT.IBinaryOpInstruction;
import com.ibm.wala.shrike.shrikeBT.IBinaryOpInstruction.Operator;
import com.ibm.wala.shrike.shrikeBT.IComparisonInstruction;
import com.ibm.wala.shrike.shrikeBT.IConditionalBranchInstruction;
import com.ibm.wala.shrike.shrikeBT.IShiftInstruction;
import com.ibm.wala.types.TypeReference;

/// Java numeric types, arithmetic and conversions. One instance per module.
///
/// @hidden
public final class JavaNumbers {
    private final Llvm llvm;
    private boolean floating;

    public JavaNumbers(Llvm llvm) {
        this.llvm = llvm;
    }

    public MemorySegment type(TypeReference type) {
        // Even a narrow Java parameter receives the caller's full int operand.
        return narrow(type) ? llvm.i32 : storageType(llvm, type);
    }

    public static MemorySegment storageType(Llvm llvm, TypeReference type) {
        if (type == TypeReference.Boolean) return llvm.i1;
        if (type == TypeReference.Byte) return llvm.i8;
        if (type == TypeReference.Char || type == TypeReference.Short) return llvm.i16;
        if (type == TypeReference.Int) return llvm.i32;
        if (type == TypeReference.Long) return llvm.i64;
        if (type == TypeReference.Float) return llvm.f32;
        if (type == TypeReference.Double) return llvm.f64;
        throw new IllegalArgumentException("Unsupported numeric type " + type);
    }

    private static boolean narrow(TypeReference type) {
        return type == TypeReference.Boolean || type == TypeReference.Byte
                || type == TypeReference.Short || type == TypeReference.Char;
    }

    public MemorySegment stored(TypeReference type, MemorySegment value) {
        return narrow(type) ? llvm.cast("trunc", value, storageType(llvm, type)) : value;
    }

    public MemorySegment loaded(TypeReference type, MemorySegment value) {
        if (!narrow(type)) return value;
        boolean unsigned = type == TypeReference.Char || type == TypeReference.Boolean;
        return llvm.cast(unsigned ? "zext" : "sext", value, llvm.i32);
    }

    public MemorySegment normalize(TypeReference type, MemorySegment value) {
        return loaded(type, stored(type, value));
    }

    public MemorySegment convert(TypeReference to, MemorySegment value) {
        var from = llvm.typeOf(value);
        if (to == TypeReference.Float || to == TypeReference.Double) {
            floating = true;
            String op = real(from) ? (to == TypeReference.Float ? "fptrunc" : "fpext") : "sitofp";
            return llvm.cast(op, value, type(to));
        }
        if (real(from)) {
            floating = true;
            var bits = to == TypeReference.Long ? "i64" : "i32";
            var precision = from.equals(llvm.f32) ? "f32" : "f64";
            var integer = llvm.intrinsic("llvm.fptosi.sat." + bits + "." + precision, type(to), value);
            return normalize(to, integer);
        }
        if (to == TypeReference.Long) return llvm.cast("sext", value, llvm.i64);
        if (to == TypeReference.Int) return llvm.cast("trunc", value, llvm.i32);
        if (narrow(to)) return normalize(to, value);
        throw new IllegalArgumentException("Unsupported conversion to " + to);
    }

    private boolean real(MemorySegment type) {
        return type.equals(llvm.f32) || type.equals(llvm.f64);
    }

    public boolean usesFloatingPoint() {
        return floating;
    }

    public MemorySegment negate(MemorySegment value) {
        var type = llvm.typeOf(value);
        return real(type) ? llvm.fneg(value) : llvm.binary("sub", llvm.zero(type), value);
    }

    public MemorySegment fma(MemorySegment a, MemorySegment b, MemorySegment c) {
        floating = true;
        var type = llvm.typeOf(a);
        // Zig's Windows fallback can produce NaN when the exact product underflows. Import UCRT directly.
        if (llvm.windows) return llvm.dllImport(type.equals(llvm.f32) ? "fmaf" : "fma", type, a, b, c);
        return llvm.intrinsic(type.equals(llvm.f32) ? "llvm.fma.f32" : "llvm.fma.f64", type, a, b, c);
    }

    /// Emits Java shifts and arithmetic. Only integer division and remainder trap on zero.
    ///
    /// @param function enclosing LLVM function
    /// @param op WALA numeric operator
    /// @param left operand that determines the result width
    /// @param right second operand, an int for shift distances
    /// @param failure emitter for the Java failure status
    /// @return the result on the normal path
    public MemorySegment binary(MemorySegment function, IBinaryOpInstruction.IOperator op, MemorySegment left,
                                MemorySegment right, IntConsumer failure) {
        var type = llvm.typeOf(left);
        if (real(type)) {
            floating = true;
            return llvm.binary("f" + op, left, right);
        }
        if (op instanceof IShiftInstruction.Operator shift) {
            // The shift count is always an int, even when the shifted value is a long.
            boolean wide = type.equals(llvm.i64);
            var distance = llvm.binary("and", right, llvm.constant(llvm.i32, wide ? 63 : 31));
            var operation = switch (shift) {
                case SHL -> "shl";
                case SHR -> "ashr";
                case USHR -> "lshr";
            };
            return llvm.binary(operation, left, wide ? llvm.cast("zext", distance, type) : distance);
        }
        if (op == Operator.DIV || op == Operator.REM) {
            var zero = llvm.constant(type, 0);
            llvm.require(function, llvm.compare("ne", right, zero), () -> failure.accept(2));
            // LLVM division and remainder overflow at MIN / -1. Java negation wraps.
            var negate = llvm.compare("eq", right, llvm.constant(type, -1));
            var divisor = llvm.select(negate, llvm.constant(type, 1), right);
            if (op == Operator.REM) return llvm.binary("srem", left, divisor);
            return llvm.select(negate, llvm.binary("sub", zero, left), llvm.binary("sdiv", left, divisor));
        }
        return llvm.binary(op.toString(), left, right);
    }

    public MemorySegment compare(IComparisonInstruction.Operator op, MemorySegment left, MemorySegment right) {
        boolean integral = op == IComparisonInstruction.Operator.CMP;
        floating |= !integral;
        // Exactly one predicate accepts unordered operands, selecting the Java NaN bias.
        var less = integral ? llvm.compare("slt", left, right)
                : llvm.fcmp(op == IComparisonInstruction.Operator.CMPL ? "ult" : "olt", left, right);
        var greater = integral ? llvm.compare("sgt", left, right)
                : llvm.fcmp(op == IComparisonInstruction.Operator.CMPG ? "ugt" : "ogt", left, right);
        return llvm.binary("sub", llvm.cast("zext", greater, llvm.i32), llvm.cast("zext", less, llvm.i32));
    }

    public MemorySegment condition(IConditionalBranchInstruction.IOperator op, MemorySegment left, MemorySegment right) {
        var predicate = op.toString();
        return llvm.compare(predicate.equals("eq") || predicate.equals("ne") ? predicate : "s" + predicate, left, right);
    }
}
