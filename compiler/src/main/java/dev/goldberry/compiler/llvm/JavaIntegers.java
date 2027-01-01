package dev.goldberry.compiler.llvm;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.shrike.shrikeBT.IBinaryOpInstruction;
import com.ibm.wala.shrike.shrikeBT.IBinaryOpInstruction.Operator;
import com.ibm.wala.shrike.shrikeBT.IComparisonInstruction;
import com.ibm.wala.shrike.shrikeBT.IConditionalBranchInstruction;
import com.ibm.wala.shrike.shrikeBT.IShiftInstruction;
import com.ibm.wala.types.TypeReference;

/// Java integer rules that differ from LLVM's native arithmetic. One instance per module.
final class JavaIntegers {
    private final Llvm llvm;

    JavaIntegers(Llvm llvm) {
        this.llvm = llvm;
    }

    MemorySegment type(TypeReference type) {
        if (type == TypeReference.Int) return llvm.i32;
        if (type == TypeReference.Long) return llvm.i64;
        throw new IllegalArgumentException("Unsupported integer type " + type);
    }

    MemorySegment convert(TypeReference to, MemorySegment value) {
        if (to == TypeReference.Long) return llvm.cast("sext", value, llvm.i64);
        if (to == TypeReference.Int) return llvm.cast("trunc", value, llvm.i32);
        if (to == TypeReference.Char) return llvm.cast("zext", llvm.cast("trunc", value, llvm.i16), llvm.i32);
        if (to == TypeReference.Byte || to == TypeReference.Short)
            return llvm.cast("sext", llvm.cast("trunc", value, to == TypeReference.Byte ? llvm.i8 : llvm.i16), llvm.i32);
        throw new IllegalArgumentException("Unsupported conversion to " + to);
    }

    MemorySegment binary(MemorySegment function, IBinaryOpInstruction.IOperator op, MemorySegment left, MemorySegment right) {
        var type = llvm.typeOf(left);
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
            var fail = llvm.block(function, "zero");
            var next = llvm.block(function, "nonzero");
            var zero = llvm.constant(type, 0);
            llvm.branch(llvm.compare("eq", right, zero), fail, next);
            llvm.position(fail);
            llvm.ret(llvm.constant(llvm.i32, 2));
            llvm.position(next);
            // LLVM division and remainder overflow at MIN / -1. Java negation wraps.
            var negate = llvm.compare("eq", right, llvm.constant(type, -1));
            var divisor = llvm.select(negate, llvm.constant(type, 1), right);
            if (op == Operator.REM) return llvm.binary("srem", left, divisor);
            return llvm.select(negate, llvm.binary("sub", zero, left), llvm.binary("sdiv", left, divisor));
        }
        return llvm.binary(op.toString(), left, right);
    }

    MemorySegment compare(IComparisonInstruction.Operator op, MemorySegment left, MemorySegment right) {
        if (op != IComparisonInstruction.Operator.CMP) throw new IllegalArgumentException("Unsupported comparison " + op);
        var less = llvm.compare("slt", left, right);
        var greater = llvm.compare("sgt", left, right);
        return llvm.binary("sub", llvm.cast("zext", greater, llvm.i32), llvm.cast("zext", less, llvm.i32));
    }

    MemorySegment condition(IConditionalBranchInstruction.IOperator op, MemorySegment left, MemorySegment right) {
        var predicate = op.toString();
        return llvm.compare(predicate.equals("eq") || predicate.equals("ne") ? predicate : "s" + predicate, left, right);
    }
}
