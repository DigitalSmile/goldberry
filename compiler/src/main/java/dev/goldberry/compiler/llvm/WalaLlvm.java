package dev.goldberry.compiler.llvm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import dev.goldberry.compiler.llvm.ir.Llvm;
import dev.goldberry.compiler.llvm.module.KernelModule;
import dev.goldberry.compiler.wala.Program;

/// Emits a WALA application graph as a native object. Each emission owns its LLVM context.
public final class WalaLlvm {
    private WalaLlvm() {}

    /// Writes a native object to a new directory. Every object supplies the worker entry.
    /// Self-contained code also exports `kernel` for direct callers.
    ///
    /// @param program WALA application graph with a selected static `(II)I` entry
    /// @param library path to the LLVM 21 shared library
    /// @param target destination architecture and platform
    /// @param output new directory for `kernel.o`
    /// @throws IOException if the output cannot be written
    public static void emit(Program program, Path library, String target, Path output) throws IOException {
        try (var llvm = new Llvm(library, target)) {
            var module = new KernelModule(llvm, program);
            export(module);
            for (var node : program.nodes()) new MethodEmitter(module, node, module.function(node)).emit();
            module.mirrors.emitQueries();
            llvm.emit(Files.createDirectory(output).resolve("kernel.o"));
        }
    }

    private static void export(KernelModule module) {
        var llvm = module.llvm;
        var storage = module.storage;
        var exceptions = module.exceptions;
        var body = module.function(module.program.entry());
        var entry = llvm.function("gb_managed_v1", llvm.i32, llvm.ptr, llvm.ptr, llvm.i32, llvm.i32, llvm.ptr);
        llvm.position(llvm.block(entry, "entry"));
        var x = llvm.param(entry, 2);
        var y = llvm.param(entry, 3);
        var result = llvm.param(entry, 4);
        var heap = llvm.param(entry, 0);
        var parent = llvm.param(entry, 1);
        var none = llvm.zero(llvm.ptr);
        if (storage.heap == null) {
            exceptions.report(entry, heap, parent, 0, none);
            llvm.ret(llvm.call(body, storage.prepare(), result, heap, parent, none, none, x, y));
            var direct = llvm.function("kernel", llvm.i32, llvm.i32, llvm.i32, llvm.ptr);
            llvm.position(llvm.block(direct, "entry"));
            llvm.ret(llvm.call(body, storage.prepare(), llvm.param(direct, 2), none, none, none, none,
                    llvm.param(direct, 0), llvm.param(direct, 1)));
        } else {
            storage.heap.enter(entry, heap);
            var state = storage.attach(entry, heap, parent);
            var pending = llvm.stackSlot(llvm.ptr);
            llvm.store(llvm.zero(llvm.ptr), pending);
            parent = storage.heap.frame(parent, pending, 1);
            var status = llvm.call(body, state, result, heap, parent, pending, llvm.zero(llvm.ptr), x, y);
            llvm.call(exceptions.pending, heap, llvm.load(llvm.ptr, pending));
            var custom = llvm.constant(llvm.i32, 12);
            llvm.ret(llvm.select(llvm.compare("ugt", status, custom), custom, status));
        }
    }
}
