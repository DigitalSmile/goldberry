package dev.goldberry.compiler.llvm.method;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.ssa.SSAInstruction;
import com.ibm.wala.ssa.SSAPhiInstruction;
import com.ibm.wala.ssa.SymbolTable;

import dev.goldberry.compiler.llvm.ir.Llvm;

/// Maps WALA value numbers in one method to LLVM values, including constants and loop phis.
///
/// @hidden
public final class SsaValues {
    private final Llvm llvm;
    private final SymbolTable symbols;
    private final MemorySegment[] values;

    public SsaValues(Llvm llvm, SymbolTable symbols) {
        this.llvm = llvm;
        this.symbols = symbols;
        values = new MemorySegment[symbols.getMaxValueNumber() + 1];
    }

    public void bind(int number, MemorySegment value) {
        values[number] = value;
    }

    public MemorySegment get(int number) {
        if (number <= 0) throw new IllegalArgumentException("Missing SSA operand");
        if (values[number] != null) return values[number];
        if (symbols.isNullConstant(number)) return llvm.zero(llvm.ptr);
        if (symbols.isStringConstant(number)) return llvm.literal(symbols.getStringValue(number));
        if (symbols.isIntegerConstant(number)) return llvm.constant(llvm.i32, symbols.getIntValue(number));
        if (symbols.isBooleanConstant(number)) return llvm.constant(llvm.i32, symbols.isTrue(number) ? 1 : 0);
        if (symbols.isLongConstant(number)) return llvm.constant(llvm.i64, symbols.getLongValue(number));
        if (symbols.isFloatConstant(number))
            return llvm.constant(llvm.f32, Float.floatToRawIntBits(symbols.getFloatValue(number)));
        if (symbols.isDoubleConstant(number))
            return llvm.constant(llvm.f64, Double.doubleToRawLongBits(symbols.getDoubleValue(number)));
        throw new IllegalArgumentException("Unsupported SSA value " + symbols.getValueString(number));
    }

    void incoming(SSAPhiInstruction phi, int index, MemorySegment source) {
        var input = get(phi.getUse(index));
        int result = phi.getDef();
        if (values[result] == null) values[result] = llvm.phi(llvm.typeOf(input));
        llvm.incoming(values[result], input, source);
    }

    public IllegalArgumentException unsupported(SSAInstruction op) {
        return new IllegalArgumentException("Unsupported WALA operation " + op.toString(symbols));
    }
}
