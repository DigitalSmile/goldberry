package dev.goldberry.compiler.wala.input;

import static com.ibm.wala.util.collections.Iterator2Iterable.make;
import static java.lang.classfile.ClassFile.ACC_PRIVATE;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static java.lang.classfile.ClassFile.ACC_SYNTHETIC;
import static java.lang.classfile.Opcode.GETSTATIC;
import static java.lang.classfile.Opcode.PUTSTATIC;
import static java.lang.constant.ConstantDescs.CD_double;
import static java.lang.constant.ConstantDescs.CD_float;
import static java.lang.constant.ConstantDescs.CD_void;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.constantpool.DoubleEntry;
import java.lang.classfile.constantpool.FloatEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.instruction.ConstantInstruction.LoadConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.Module;
import com.ibm.wala.classLoader.ModuleEntry;
import com.ibm.wala.classLoader.ShrikeClass;

/// WALA treats static field instructions as nonthrowing. Within a protected range,
/// an equivalent static call gives WALA the exceptional edge and its incoming locals.
/// The same analysis-only accessors isolate distinct NaN literals from WALA's value interning.
public final class ProtectedFields {
    private ProtectedFields() {}

    private record AnalysisClass(ModuleEntry source, byte[] bytes, Set<String> accessors) implements ModuleEntry {
        @Override public String getName() { return source.getName(); }
        @Override public String getClassName() { return source.getClassName(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public boolean isClassFile() { return true; }
        @Override public boolean isSourceFile() { return false; }
        @Override public boolean isModuleFile() { return false; }
        @Override public Module getContainer() { return source.getContainer(); }
        @Override public Module asModule() { return source.asModule(); }
    }

    /// Identifies analysis-only frames that have no Java caller-visible activation.
    ///
    /// @param method resolved WALA method
    /// @return whether this analysis introduced the method
    public static boolean isAccessor(IMethod method) {
        return method.getDeclaringClass() instanceof ShrikeClass owner
                && owner.getModuleEntry() instanceof AnalysisClass view
                && view.accessors.contains(method.getName().toString());
    }

    /// Prepares WALA's view of protected field accesses and NaN literals without modifying the class files.
    ///
    /// @param input application classes to analyze
    /// @return a module that borrows unchanged entries from the input
    /// @throws IOException if a class cannot be read
    public static Module analyze(Module input) throws IOException {
        var file = ClassFile.of(ClassFile.StackMapsOption.DROP_STACK_MAPS);
        var entries = new ArrayList<ModuleEntry>();
        var classes = new HashMap<ModuleEntry, ClassModel>();
        var names = new HashSet<String>();
        for (var entry : make(input.getEntries())) {
            entries.add(entry);
            if (!entry.isClassFile()) continue;
            ClassModel model;
            try (var stream = entry.getInputStream()) {
                model = file.parse(stream.readAllBytes());
            }
            // An inherited call in a different class can still name this class as its symbolic owner.
            boolean payload = false;
            for (var constant : model.constantPool()) {
                if (constant instanceof MemberRefEntry ref) names.add(ref.name().stringValue());
                else if (noncanonical(constant)) payload = true;
            }
            for (var method : model.methods()) {
                names.add(method.methodName().stringValue());
                var code = method.code().orElse(null);
                if (code != null && (payload || !code.exceptionHandlers().isEmpty())) classes.put(entry, model);
            }
        }
        entries.replaceAll(entry -> classes.containsKey(entry) ? analyze(file, entry, classes.get(entry), names) : entry);
        return entries::iterator;
    }

    private static boolean noncanonical(PoolEntry entry) {
        return switch (entry) {
            case FloatEntry f -> Float.floatToRawIntBits(f.floatValue()) != Float.floatToIntBits(f.floatValue());
            case DoubleEntry d -> Double.doubleToRawLongBits(d.doubleValue()) != Double.doubleToLongBits(d.doubleValue());
            default -> false;
        };
    }

    private static ModuleEntry analyze(ClassFile file, ModuleEntry source, ClassModel model, Set<String> names) {
        var accessors = new HashSet<String>();
        var literals = new HashMap<Integer, String>();
        var bytes = file.transformClass(model, (builder, element) -> {
            if (!(element instanceof MethodModel method) || !(method.code().orElse(null) instanceof CodeAttribute code)
                    || code.exceptionHandlers().isEmpty() && code.elementStream().noneMatch(op ->
                            op instanceof LoadConstantInstruction load && noncanonical(load.constantEntry()))) {
                builder.with(element);
                return;
            }
            var protectedBytes = new BitSet();
            for (var handler : code.exceptionHandlers())
                protectedBytes.set(code.labelToBci(handler.tryStart()), code.labelToBci(handler.tryEnd()));
            builder.transformMethod(method, MethodTransform.transformingCode(new CodeTransform() {
                private int offset;

                @Override
                public void accept(CodeBuilder out, CodeElement op) {
                    int start = offset;
                    if (op instanceof Instruction instruction) offset += instruction.sizeInBytes();
                    if (op instanceof LoadConstantInstruction load && noncanonical(load.constantEntry())) {
                        // Boxed Float/Double equality merges NaNs. Give each payload its own WALA symbol table.
                        var signature = MethodTypeDesc.of(load.typeKind() == TypeKind.FLOAT ? CD_float : CD_double);
                        var name = literals.computeIfAbsent(load.constantEntry().index(), _ -> {
                            var helper = accessor(names, accessors);
                            builder.withMethodBody(helper, signature, ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC,
                                    body -> body.with(load).return_(load.typeKind()));
                            return helper;
                        });
                        out.invokestatic(model.thisClass().asSymbol(), name, signature, model.flags().has(AccessFlag.INTERFACE));
                        return;
                    }
                    if (!(op instanceof FieldInstruction field) || !protectedBytes.get(start)
                            || field.opcode() != GETSTATIC && field.opcode() != PUTSTATIC || declaredHere(model, field)) {
                        out.with(op);
                        return;
                    }
                    var name = accessor(names, accessors);
                    boolean read = field.opcode() == GETSTATIC;
                    var type = field.typeSymbol();
                    var signature = read ? MethodTypeDesc.of(type) : MethodTypeDesc.of(CD_void, type);
                    builder.withMethodBody(name, signature, ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, body -> {
                        var kind = TypeKind.from(type).asLoadable();
                        if (!read) body.loadLocal(kind, 0);
                        body.with(field).return_(read ? kind : TypeKind.VOID);
                    });
                    out.invokestatic(model.thisClass().asSymbol(), name, signature, model.flags().has(AccessFlag.INTERFACE));
                }
            }));
        });
        return accessors.isEmpty() ? source : new AnalysisClass(source, bytes, accessors);
    }

    private static String accessor(Set<String> names, Set<String> accessors) {
        int index = accessors.size();
        String name;
        do name = "$gb$field$" + index++; while (names.contains(name) || !accessors.add(name));
        return name;
    }

    // The caller's own fields need no initialization check. Final writes must stay in <clinit>.
    private static boolean declaredHere(ClassModel model, FieldInstruction field) {
        return model.thisClass().equals(field.owner()) && model.fields().stream()
                .anyMatch(f -> f.fieldName().equals(field.name()) && f.fieldType().equals(field.type()));
    }
}
