package dev.goldberry.compiler.llvm.calls;

import java.lang.foreign.MemorySegment;

import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.types.TypeReference;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.method.ExceptionFlow;
import dev.goldberry.compiler.llvm.method.MethodFrame;
import dev.goldberry.compiler.llvm.runtime.Throwables;
import dev.goldberry.compiler.wala.Program;

/// Emits explicit VM operations and library instance methods supplied by the runtime.
final class LibraryCalls {
    private final MethodFrame method;
    private final ExceptionFlow failures;
    private final Llvm llvm;
    private final Throwables exceptions;

    LibraryCalls(MethodFrame method, ExceptionFlow failures) {
        this.method = method;
        this.failures = failures;
        llvm = method.llvm;
        exceptions = method.module.exceptions;
    }

    MemorySegment nativeCall(SSAInvokeInstruction call, IMethod target) {
        if (call.getDeclaredTarget().getDeclaringClass().isArrayType()
                && target.getSelector().toString().equals("clone()Ljava/lang/Object;")) {
            var source = method.values.get(call.getReceiver());
            var copy = llvm.call(method.module.arrays.cloneArray, method.heap, method.frame, source);
            llvm.require(method.function, llvm.compare("ne", copy, llvm.zero(llvm.ptr)), () -> failures.fail(call, 5));
            return copy;
        }
        var caller = method.node.getMethod();
        if (target.getDeclaringClass().getReference() == TypeReference.JavaLangClass
                && target.getSelector().toString().equals("getPrimitiveClass(Ljava/lang/String;)Ljava/lang/Class;")
                && caller.isClinit() && !Program.application(caller.getDeclaringClass())) {
            var symbols = method.node.getIR().getSymbolTable();
            int name = call.getUse(0);
            if (symbols.isStringConstant(name)) return method.module.mirrors.primitive(symbols.getStringValue(name));
        }
        if (!call.isStatic()) {
            if (target.getDeclaringClass().getReference() == TypeReference.JavaLangObject
                    && target.getSelector().toString().equals("getClass()Ljava/lang/Class;"))
                return runtimeClass(call.getReceiver());
            if (target.getDeclaringClass().getReference() == TypeReference.JavaLangClass)
                return classQuery(call, method.values.get(call.getReceiver()));
        }
        throw new IllegalArgumentException("Unsupported native call " + target.getSignature());
    }

    private MemorySegment runtimeClass(int number) {
        return method.module.mirrors.of(method.values.get(number), method.permanentType(number));
    }

    private MemorySegment classQuery(SSAInvokeInstruction call, MemorySegment receiver) {
        var mirrors = method.module.mirrors;
        var selector = call.getDeclaredTarget().getSelector().toString();
        return switch (selector) {
            case "desiredAssertionStatus()Z" -> llvm.zero(llvm.i32);
            case "isAssignableFrom(Ljava/lang/Class;)Z" -> {
                var source = method.values.get(call.getUse(1));
                failures.requireNonNull(call, source);
                yield mirrors.accepts(receiver, source);
            }
            case "isInstance(Ljava/lang/Object;)Z" -> {
                int argument = call.getUse(1);
                var present = llvm.compare("ne", method.values.get(argument), llvm.zero(llvm.ptr));
                yield llvm.select(present, mirrors.accepts(receiver, runtimeClass(argument)), llvm.zero(llvm.i32));
            }
            default -> mirrors.query(receiver, selector);
        };
    }

    void arrayCopy(SSAInvokeInstruction call) {
        if (method.module.arrays == null) {
            PrimitiveCopy.emit(method, failures, call);
            return;
        }
        var values = method.values;
        var source = values.get(call.getUse(0));
        var target = values.get(call.getUse(2));
        // Permanent strings and metadata have no heap header.
        if (method.permanent(call.getUse(0)) || method.permanent(call.getUse(2))) {
            failures.requireNonNull(call, source);
            failures.requireNonNull(call, target);
            failures.check(call, llvm.constant(llvm.i32, 12), 12);
            return;
        }
        var status = method.module.arrays.copy(source, values.get(call.getUse(1)), target,
                values.get(call.getUse(3)), values.get(call.getUse(4)));
        failures.check(call, status, 6, 12, 3);
    }

    MemorySegment emit(SSAInvokeInstruction call, MemorySegment receiver) {
        var target = call.getDeclaredTarget();
        var selector = target.getSelector().toString();
        var owner = target.getDeclaringClass();
        var values = method.values;
        if (selector.equals("equals(Ljava/lang/Object;)Z")
                && method.permanentType(call.getReceiver()) == TypeReference.JavaLangClass)
            return llvm.cast("zext", llvm.compare("eq", receiver, values.get(call.getUse(1))), llvm.i32);
        if (owner.getName().equals(TypeReference.JavaLangClass.getName())) return classQuery(call, receiver);
        if (owner.getName().toString().equals("Ljava/lang/Module")) return method.module.mirrors.module(receiver, selector);
        if (owner.getName().toString().equals("Ljava/lang/StackTraceElement"))
            return exceptions.stackElement(receiver, selector);
        if (owner.getName().equals(TypeReference.JavaLangString.getName())) {
            if (selector.equals("length()I")) return llvm.call(exceptions.length, receiver);
            if (selector.equals("equals(Ljava/lang/Object;)Z")) {
                int argument = call.getUse(1);
                if (!method.text(argument)) return llvm.zero(llvm.i32);
                return llvm.call(exceptions.equals, receiver, values.get(argument));
            }
        }
        if (!method.module.storage.types.isThrowable(owner))
            throw new IllegalArgumentException("Unsupported library call " + target);
        if (target.isInit() && owner.getName().equals(TypeReference.JavaLangExceptionInInitializerError.getName())) {
            boolean takesCause = selector.equals("<init>(Ljava/lang/Throwable;)V");
            var cause = takesCause ? values.get(call.getUse(1)) : llvm.zero(llvm.ptr);
            llvm.call(exceptions.setCause, receiver, cause);
            if (takesCause) return receiver;
        }
        return switch (selector) {
            case "<init>()V" -> receiver;
            case "<init>(Ljava/lang/String;)V" ->
                    llvm.call(exceptions.setMessage, receiver, values.get(call.getUse(1)));
            case "<init>(Ljava/lang/Throwable;)V" -> {
                var result = llvm.call(exceptions.fromCause, method.heap, method.frame, receiver,
                        values.get(call.getUse(1)));
                failures.check(call, result, 5);
                yield result;
            }
            case "<init>(Ljava/lang/String;Ljava/lang/Throwable;)V" -> {
                llvm.call(exceptions.setMessage, receiver, values.get(call.getUse(1)));
                yield llvm.call(exceptions.setCause, receiver, values.get(call.getUse(2)));
            }
            case "<init>(Ljava/lang/String;Ljava/lang/Throwable;ZZ)V" ->
                    llvm.call(exceptions.init, receiver, values.get(call.getUse(1)), values.get(call.getUse(2)),
                            values.get(call.getUse(3)), values.get(call.getUse(4)));
            case "getMessage()Ljava/lang/String;", "getLocalizedMessage()Ljava/lang/String;" ->
                    llvm.call(exceptions.message, receiver);
            case "getCause()Ljava/lang/Throwable;", "getException()Ljava/lang/Throwable;" ->
                    llvm.call(exceptions.cause, receiver);
            case "initCause(Ljava/lang/Throwable;)Ljava/lang/Throwable;" -> {
                var result = llvm.call(exceptions.initCause, receiver, values.get(call.getUse(1)));
                failures.check(call, result, 9, 10);
                yield receiver;
            }
            case "addSuppressed(Ljava/lang/Throwable;)V" -> {
                var result = llvm.call(exceptions.suppress, method.heap, method.frame, receiver,
                        values.get(call.getUse(1)));
                failures.check(call, result, 5, 6, 9);
                yield result;
            }
            case "getSuppressed()[Ljava/lang/Throwable;", "getStackTrace()[Ljava/lang/StackTraceElement;" -> {
                var service = selector.startsWith("getSuppressed") ? exceptions.suppressedArray : exceptions.stackArray;
                var array = llvm.call(service, method.heap, method.frame, receiver);
                llvm.require(method.function, llvm.compare("ne", array, llvm.zero(llvm.ptr)),
                        () -> failures.fail(call, 5));
                yield array;
            }
            default -> throw new IllegalArgumentException("Unsupported Throwable call " + target);
        };
    }
}
