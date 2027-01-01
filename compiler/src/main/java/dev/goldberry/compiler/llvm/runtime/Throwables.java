package dev.goldberry.compiler.llvm.runtime;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IField;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.ShrikeClass;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.wala.Program;
import dev.goldberry.compiler.wala.analysis.LiveReferences;
import dev.goldberry.compiler.wala.exceptions.ThrowableTypes;

/// Emits the native throwable ABI, including immutable source metadata and
/// the application fields following the two runtime-owned reference slots.
///
/// @hidden
public final class Throwables {
    private static final int RESERVED = 2;
    private final Llvm llvm;
    private final ManagedHeap heap;
    private final ThrowableTypes types;
    private final Map<IClass, Layout> layouts = new HashMap<>();
    private final MemorySegment traceType;
    private final MemorySegment construct, failure, fields;
    public final MemorySegment pending, message, setMessage, cause, setCause, initCause, fromCause, suppress;
    public final MemorySegment stackArray, suppressedArray, length, equals, kind, init;

    private record Layout(MemorySegment scalars, int references, Map<IField, Integer> indices) {}

    public Throwables(Llvm llvm, ManagedHeap heap, ThrowableTypes types) {
        this.llvm = llvm;
        this.heap = heap;
        this.types = types;
        var ptr = llvm.ptr;
        traceType = llvm.structType(ptr, ptr, ptr, ptr, llvm.i32);
        if (llvm.size(traceType) != 40 || llvm.alignment(traceType) != 8
                || llvm.offset(traceType, 0) != 0 || llvm.offset(traceType, 1) != 8 || llvm.offset(traceType, 2) != 16
                || llvm.offset(traceType, 3) != 24 || llvm.offset(traceType, 4) != 32)
            throw new IllegalArgumentException("Target layout is incompatible with gb_trace");
        construct = llvm.function("gb_rt_v1_throwable", ptr, ptr, ptr, llvm.i32, ptr, ptr, llvm.i64, llvm.i64);
        failure = llvm.function("gb_rt_v1_failure", ptr, ptr, ptr, llvm.i32, ptr, ptr);
        fields = llvm.function("gb_rt_v1_fields", ptr, ptr);
        kind = llvm.function("gb_rt_v1_kind", llvm.i32, ptr);
        pending = llvm.function("gb_rt_v1_pending", llvm.voidType, ptr, ptr);
        message = llvm.function("gb_rt_v1_message", ptr, ptr);
        setMessage = llvm.function("gb_rt_v1_set_message", llvm.voidType, ptr, ptr);
        cause = llvm.function("gb_rt_v1_cause", ptr, ptr);
        setCause = llvm.function("gb_rt_v1_set_cause", llvm.voidType, ptr, ptr);
        initCause = llvm.function("gb_rt_v1_init_cause", llvm.i32, ptr, ptr);
        init = llvm.function("gb_rt_v1_init_throwable", llvm.voidType, ptr, ptr, ptr, llvm.i32, llvm.i32);
        fromCause = llvm.function("gb_rt_v1_from_cause", llvm.i32, ptr, ptr, ptr, ptr);
        suppress = llvm.function("gb_rt_v1_suppress", llvm.i32, ptr, ptr, ptr, ptr);
        stackArray = llvm.function("gb_rt_v1_stack_array", ptr, ptr, ptr, ptr);
        suppressedArray = llvm.function("gb_rt_v1_suppressed_array", ptr, ptr, ptr, ptr);
        length = llvm.function("gb_rt_v1_text_length", llvm.i32, ptr);
        equals = llvm.function("gb_rt_v1_text_equals", llvm.i32, ptr, ptr);
    }

    private MemorySegment className(IClass type) {
        return llvm.literal(type.getName().toString().substring(1).replace('/', '.'));
    }

    public MemorySegment enter(IMethod method, MemorySegment caller) {
        var owner = (ShrikeClass) method.getDeclaringClass();
        var source = ClassFile.of().parse(owner.getReader().getBytes()).findAttribute(Attributes.sourceFile())
                .map(attr -> attr.sourceFile().stringValue()).orElse(null);
        var trace = llvm.stackSlot(traceType);
        llvm.store(caller, llvm.field(traceType, trace, 0));
        llvm.store(className(owner), llvm.field(traceType, trace, 1));
        llvm.store(llvm.literal(method.getName().toString()), llvm.field(traceType, trace, 2));
        llvm.store(llvm.literal(source), llvm.field(traceType, trace, 3));
        line(trace, -1);
        return trace;
    }

    public void line(MemorySegment trace, int line) {
        llvm.store(llvm.constant(llvm.i32, line), llvm.field(traceType, trace, 4));
    }

    public MemorySegment stackElement(MemorySegment object, String selector) {
        int field = switch (selector) {
            case "getClassName()Ljava/lang/String;" -> 1;
            case "getMethodName()Ljava/lang/String;" -> 2;
            case "getFileName()Ljava/lang/String;" -> 3;
            case "getLineNumber()I" -> 4;
            default -> throw new IllegalArgumentException("Unsupported StackTraceElement method " + selector);
        };
        return llvm.load(field == 4 ? llvm.i32 : llvm.ptr, llvm.field(traceType, heap.data(object), field));
    }

    public MemorySegment implicit(MemorySegment worker, MemorySegment frame, int code, MemorySegment trace) {
        return llvm.call(failure, worker, frame, llvm.constant(llvm.i32, code), className(types.type(code)), trace);
    }

    /// A null heap is a direct caller. Older workers have no reporter and still receive the status.
    ///
    /// @param function enclosing LLVM function
    /// @param worker heap carrying the optional diagnostic callback
    /// @param parent caller's root frame
    /// @param code failure status, or zero to clear the previous failure
    /// @param trace Java frame chain to snapshot
    public void report(MemorySegment function, MemorySegment worker, MemorySegment parent, int code, MemorySegment trace) {
        var done = llvm.block(function, "reported");
        var check = llvm.block(function, "worker");
        var report = llvm.block(function, "report");
        llvm.branch(llvm.compare("eq", worker, llvm.zero(llvm.ptr)), done, check);
        llvm.position(check);
        llvm.branch(llvm.compare("eq", llvm.load(llvm.i64, worker), llvm.constant(llvm.i64, 1)), report, done);
        llvm.position(report);
        var address = llvm.address(llvm.i64, worker, llvm.constant(llvm.i32, 1));
        var name = code == 0 ? llvm.zero(llvm.ptr) : className(types.type(code));
        llvm.callReporter(llvm.load(llvm.ptr, address), worker, parent, llvm.constant(llvm.i32, code), name, trace);
        llvm.branch(done);
        llvm.position(done);
    }

    public MemorySegment create(MemorySegment worker, MemorySegment frame, int code, MemorySegment trace) {
        var type = types.type(code);
        var layout = layout(type);
        return llvm.call(construct, worker, frame, llvm.constant(llvm.i32, code), className(type), trace,
                llvm.constant(llvm.i64, layout.references()), llvm.constant(llvm.i64, llvm.size(layout.scalars())));
    }

    public MemorySegment address(MemorySegment receiver, IField field) {
        var layout = layout(field.getDeclaringClass());
        int index = layout.indices().get(field);
        if (LiveReferences.managed(field.getFieldTypeReference())) return heap.slot(receiver, RESERVED + index);
        return llvm.field(layout.scalars(), llvm.call(fields, receiver), index);
    }

    private Layout layout(IClass owner) {
        return layouts.computeIfAbsent(owner, type -> {
            var classes = new ArrayList<IClass>();
            for (var c = type; Program.application(c); c = c.getSuperclass()) classes.add(c);
            var indices = new LinkedHashMap<IField, Integer>();
            var scalars = new ArrayList<MemorySegment>();
            int references = 0;
            // Superclass fields keep the same offsets in every subclass.
            for (var c : classes.reversed()) {
                for (var field : c.getDeclaredInstanceFields()) {
                    var t = field.getFieldTypeReference();
                    if (LiveReferences.managed(t)) {
                        indices.put(field, references++);
                    } else {
                        indices.put(field, scalars.size());
                        if (t == TypeReference.Int) scalars.add(llvm.i32);
                        else if (t == TypeReference.Long) scalars.add(llvm.i64);
                        else if (t.getName().equals(TypeReference.JavaLangString.getName())) scalars.add(llvm.ptr);
                        else throw new IllegalArgumentException("Unsupported throwable field " + field);
                    }
                }
            }
            return new Layout(llvm.structType(scalars.toArray(MemorySegment[]::new)), references, indices);
        });
    }
}
