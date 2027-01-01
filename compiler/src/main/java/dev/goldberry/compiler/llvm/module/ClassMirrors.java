package dev.goldberry.compiler.llvm.module;

import java.lang.constant.ClassDesc;
import java.lang.foreign.MemorySegment;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.wala.Program;

/// Immutable class metadata shared by literals, JDK initializers and runtime queries in one image.
///
/// @hidden
public final class ClassMirrors {
    private static final int PRIMITIVE = 1, ARRAY = 2, INTERFACE = 3;
    private final KernelModule module;
    private final Llvm llvm;
    private final IClassHierarchy hierarchy;
    private final Map<TypeReference, MemorySegment> mirrors = new LinkedHashMap<>();
    private final MemorySegment layout, moduleLayout;
    private MemorySegment base, application, runtimeClass, assignable;

    ClassMirrors(KernelModule module) {
        this.module = module;
        llvm = module.llvm;
        hierarchy = module.program.graph().getClassHierarchy();
        var ptr = llvm.ptr;
        layout = llvm.structType(ptr, ptr, ptr, ptr, ptr, ptr, llvm.i32, llvm.i32);
        moduleLayout = llvm.structType(ptr, ptr);
    }

    public MemorySegment literal(IClass caller, TypeReference type) {
        return mirror(resolve(caller, type));
    }

    private TypeReference resolve(IClass caller, TypeReference type) {
        if (type.isPrimitiveType()) return type;
        if (type.isArrayType()) return resolve(caller, type.getArrayElementType()).getArrayTypeForElementType();
        var resolved = hierarchy.lookupClass(type);
        if (resolved == null) throw new IllegalArgumentException("Unresolved class literal " + type);
        if (!Program.accessible(resolved, caller, true, false))
            throw new IllegalArgumentException("Inaccessible class literal " + type);
        return resolved.getReference();
    }

    public MemorySegment primitive(String name) {
        var primitive = Class.forPrimitiveName(name);
        if (primitive == null) throw new IllegalArgumentException("Unknown primitive " + name);
        return mirror(TypeReference.findOrCreate(ClassLoaderReference.Primordial, primitive.descriptorString()));
    }

    private MemorySegment owner(TypeReference type) {
        if (type.getClassLoader() == ClassLoaderReference.Primordial) {
            if (base == null) base = llvm.metadata("java.base", llvm.literal("java.base"), llvm.zero(llvm.ptr));
            return base;
        }
        if (application == null)
            application = llvm.metadata("unnamed", llvm.zero(llvm.ptr), llvm.metadata("loader", llvm.literal("app")));
        return application;
    }

    private MemorySegment mirror(TypeReference type) {
        if (type == null) return llvm.zero(llvm.ptr);
        var existing = mirrors.get(type);
        if (existing != null) return existing;
        var element = type.isArrayType() ? type.getInnermostElementType() : type;
        var descriptor = type.getName().toUnicodeString() + (element.isPrimitiveType() ? "" : ";");
        var binary = element.isPrimitiveType() ? ClassDesc.ofDescriptor(element.getName().toString()).displayName()
                : element.getName().toUnicodeString().substring(1).replace('/', '.');
        var name = type.isArrayType() ? descriptor.replace('/', '.') : binary;
        var typeName = type.isArrayType() ? binary + "[]".repeat(type.getDimensionality()) : binary;
        TypeReference component = null, parent = null;
        int kind = 0;
        if (type.isPrimitiveType()) {
            kind = PRIMITIVE;
        } else if (type.isArrayType()) {
            kind = ARRAY;
            component = type.getArrayElementType();
            parent = TypeReference.JavaLangObject;
        } else {
            var klass = hierarchy.lookupClass(type);
            if (klass.isInterface()) kind = INTERFACE;
            else if (klass.getSuperclass() != null) parent = klass.getSuperclass().getReference();
        }
        // Resolve related mirrors before taking this type's index in declaration order.
        var superclass = mirror(parent);
        var elementClass = mirror(component);
        var result = llvm.metadata("class." + name, llvm.literal(name), llvm.literal(typeName),
                llvm.literal(descriptor), superclass, elementClass, owner(type),
                llvm.constant(llvm.i32, kind), llvm.constant(llvm.i32, mirrors.size()));
        mirrors.put(type, result);
        return result;
    }

    public MemorySegment query(MemorySegment receiver, String selector) {
        return switch (selector) {
            case "getName()Ljava/lang/String;" -> field(receiver, 0);
            case "getTypeName()Ljava/lang/String;" -> field(receiver, 1);
            case "descriptorString()Ljava/lang/String;" -> field(receiver, 2);
            case "getSuperclass()Ljava/lang/Class;" -> field(receiver, 3);
            case "getComponentType()Ljava/lang/Class;", "componentType()Ljava/lang/Class;" -> field(receiver, 4);
            case "getModule()Ljava/lang/Module;" -> field(receiver, 5);
            case "getClassLoader()Ljava/lang/ClassLoader;" -> module(field(receiver, 5), selector);
            case "isPrimitive()Z" -> kind(receiver, PRIMITIVE);
            case "isArray()Z" -> kind(receiver, ARRAY);
            case "isInterface()Z" -> kind(receiver, INTERFACE);
            default -> throw new IllegalArgumentException("Unsupported Class call " + selector);
        };
    }

    public MemorySegment module(MemorySegment receiver, String selector) {
        return switch (selector) {
            case "getName()Ljava/lang/String;" -> llvm.load(llvm.ptr, receiver);
            case "getClassLoader()Ljava/lang/ClassLoader;" -> llvm.load(llvm.ptr, llvm.field(moduleLayout, receiver, 1));
            default -> throw new IllegalArgumentException("Unsupported Module call " + selector);
        };
    }

    private MemorySegment field(MemorySegment receiver, int index) {
        return llvm.load(llvm.ptr, llvm.field(layout, receiver, index));
    }

    private MemorySegment kind(MemorySegment receiver, int expected) {
        var actual = llvm.load(llvm.i32, llvm.field(layout, receiver, 6));
        return llvm.cast("zext", llvm.compare("eq", actual, llvm.constant(llvm.i32, expected)), llvm.i32);
    }

    public MemorySegment of(MemorySegment object, TypeReference permanent) {
        if (permanent != null) {
            if (permanent.getName().toString().equals("Ljava/lang/ClassLoader"))
                throw new IllegalArgumentException("Opaque application class loader");
            return mirror(permanent);
        }
        if (runtimeClass == null) {
            runtimeClass = llvm.function("class.of", llvm.ptr, llvm.ptr);
            llvm.internal(runtimeClass);
        }
        return llvm.call(runtimeClass, object);
    }

    public MemorySegment accepts(MemorySegment target, MemorySegment source) {
        if (assignable == null) {
            assignable = llvm.function("class.accepts", llvm.i32, llvm.ptr, llvm.ptr);
            llvm.internal(assignable);
        }
        return llvm.call(assignable, target, source);
    }

    /// Complete the closed set of mirrors before computing relationships between them.
    public void emitQueries() {
        if (runtimeClass != null) emitRuntimeClass();
        if (assignable != null) emitAssignability();
    }

    private void emitRuntimeClass() {
        llvm.position(llvm.block(runtimeClass, "entry"));
        var object = llvm.param(runtimeClass, 0);
        var component = llvm.call(module.arrays.component, object);
        var kind = llvm.call(module.exceptions.kind, object);
        // A stack frame element is the only other object visible to Java on this heap.
        var result = mirror(TypeReference.JavaLangStackTraceElement);
        var arrays = module.storage.arrayTypes;
        for (var type : arrays.concrete())
            result = llvm.select(llvm.compare("eq", component, llvm.constant(llvm.i32, arrays.component(type))),
                    mirror(type), result);
        var types = module.storage.types;
        for (int code : types.matching(TypeReference.JavaLangThrowable))
            result = llvm.select(llvm.compare("eq", kind, llvm.constant(llvm.i32, code)),
                    mirror(types.type(code).getReference()), result);
        llvm.ret(result);
    }

    private void emitAssignability() {
        llvm.position(llvm.block(assignable, "entry"));
        var target = llvm.load(llvm.i32, llvm.field(layout, llvm.param(assignable, 0), 7));
        var source = llvm.load(llvm.i32, llvm.field(layout, llvm.param(assignable, 1), 7));
        var types = List.copyOf(mirrors.keySet());
        var reject = llvm.block(assignable, "reject");
        var table = llvm.switchOn(source, reject, types.size());
        for (int i = 0; i < types.size(); i++) {
            var type = types.get(i);
            var branch = llvm.block(assignable, "type");
            llvm.addCase(table, llvm.constant(llvm.i32, i), branch);
            llvm.position(branch);
            var matches = IntStream.range(0, types.size()).filter(j -> subtype(type, types.get(j))).toArray();
            llvm.ret(llvm.cast("zext", llvm.oneOf(target, matches), llvm.i32));
        }
        llvm.position(reject);
        llvm.ret(llvm.zero(llvm.i32));
    }

    private boolean subtype(TypeReference source, TypeReference target) {
        if (source == target) return true;
        if (source.isPrimitiveType() || target.isPrimitiveType()) return false;
        if (source.isArrayType() && target.isArrayType())
            return subtype(source.getArrayElementType(), target.getArrayElementType());
        return hierarchy.isAssignableFrom(hierarchy.lookupClass(target), hierarchy.lookupClass(source));
    }
}
