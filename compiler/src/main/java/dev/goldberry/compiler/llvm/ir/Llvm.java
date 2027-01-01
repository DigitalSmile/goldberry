package dev.goldberry.compiler.llvm.ir;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// One thread-confined LLVM 21 context, module and builder. All native handles
/// returned by this class are borrowed and expire when the module is closed.
///
/// @hidden
@SuppressWarnings("restricted")
public final class Llvm implements AutoCloseable {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final int LLVM_INTERNAL_LINKAGE = 8;
    private static final int LLVM_EXTERNAL_WEAK_LINKAGE = 12;
    private static final int LLVM_RETURN_STATUS_ACTION = 2;
    private static final int LLVM_RELOC_PIC = 2;
    private static final int LLVM_OBJECT_FILE = 1;
    private static final List<String> PREDICATES = List.of(
            "eq", "ne", "ugt", "uge", "ult", "ule", "sgt", "sge", "slt", "sle");

    private final Arena arena = Arena.ofConfined();
    private final Map<String, MethodHandle> handles = new HashMap<>();
    private final Map<String, MemorySegment> literals = new HashMap<>();
    private final Map<String, MemorySegment> declarations = new HashMap<>();
    private final SymbolLookup symbols;
    private final MemorySegment machine;
    private final MemorySegment layout;
    private final MemorySegment empty;
    private final MemorySegment context;
    private final MemorySegment module;
    private final MemorySegment builder;
    final boolean x86, windows;
    private MemorySegment memset;
    final MemorySegment i1, i16;

    /// Type handles for instructions in this context only.
    public final MemorySegment i8, i32, i64, f32, f64, ptr, voidType;

    private static String triple(String target) {
        return switch (target) {
            case "x86_64-linux-musl" -> "x86_64-unknown-linux5.10.0-musl";
            case "aarch64-linux-musl" -> "aarch64-unknown-linux5.10.0-musl";
            case "x86_64-linux-gnu" -> "x86_64-unknown-linux-gnu";
            case "aarch64-linux-gnu" -> "aarch64-unknown-linux-gnu";
            case "x86_64-windows-gnu" -> "x86_64-unknown-windows-gnu";
            case "aarch64-macos" -> "arm64-apple-macosx13.0.0-unknown";
            default -> throw new IllegalArgumentException("unsupported target: " + target);
        };
    }

    private static String cpu(String target) {
        return target.startsWith("x86_64") ? "x86-64" : "generic";
    }

    /// Opens the LLVM library and selects the target data layout for this module.
    ///
    /// @param library path to LLVM 21
    /// @param target supported architecture and platform name
    public Llvm(Path library, String target) {
        try {
            String name = triple(target);
            symbols = SymbolLookup.libraryLookup(library.toAbsolutePath(), arena);
            var version = arena.allocate(JAVA_INT);
            invoke("LLVMGetVersion", null, version, NULL, NULL);
            if (version.get(JAVA_INT, 0) != 21) {
                throw new IllegalArgumentException("expected LLVM 21, found " + version.get(JAVA_INT, 0));
            }
            x86 = target.startsWith("x86_64");
            windows = target.equals("x86_64-windows-gnu");
            synchronized (Llvm.class) {
                for (String part : List.of("TargetInfo", "Target", "TargetMC", "AsmPrinter")) {
                    invoke("LLVMInitialize" + (x86 ? "X86" : "AArch64") + part, null);
                }
            }
            empty = arena.allocateFrom("");
            var triple = arena.allocateFrom(name);
            var architecture = arena.allocate(ADDRESS);
            check("LLVMGetTargetFromTriple", triple, architecture);
            machine = ref("LLVMCreateTargetMachine", architecture.get(ADDRESS, 0), triple, arena.allocateFrom(cpu(target)),
                    empty, 3, LLVM_RELOC_PIC, 0);
            layout = ref("LLVMCreateTargetDataLayout", machine);
            context = ref("LLVMContextCreate");
            module = ref("LLVMModuleCreateWithNameInContext", arena.allocateFrom("goldberry"), context);
            invoke("LLVMSetTarget", null, module, triple);
            invoke("LLVMSetModuleDataLayout", null, module, layout);
            builder = ref("LLVMCreateBuilderInContext", context);
            i1 = ref("LLVMInt1TypeInContext", context);
            i8 = ref("LLVMInt8TypeInContext", context);
            i16 = ref("LLVMInt16TypeInContext", context);
            i32 = ref("LLVMInt32TypeInContext", context);
            i64 = ref("LLVMInt64TypeInContext", context);
            f32 = ref("LLVMFloatTypeInContext", context);
            f64 = ref("LLVMDoubleTypeInContext", context);
            ptr = ref("LLVMPointerTypeInContext", context, 0);
            voidType = ref("LLVMVoidTypeInContext", context);
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    public MemorySegment function(String name, MemorySegment result, MemorySegment... parameters) {
        var type = ref("LLVMFunctionType", result, array(parameters), parameters.length, 0);
        return ref("LLVMAddFunction", module, arena.allocateFrom(name), type);
    }

    /// Immutable UTF-8 storage in the generated object. Reserve zero for the C terminator.
    ///
    /// @param value text to intern in this module, or null
    /// @return a constant pointer, null for a null value
    public MemorySegment literal(String value) {
        if (value == null) return zero(ptr);
        return literals.computeIfAbsent(value, text -> {
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            var buffer = arena.allocate(bytes.length * 2L + 1);
            long i = 0;
            for (byte b : bytes) {
                if (b == 0) {
                    buffer.set(JAVA_BYTE, i++, (byte) 0xc0);
                    b = (byte) 0x80;
                }
                buffer.set(JAVA_BYTE, i++, b);
            }
            return ref("LLVMBuildGlobalStringPtr", builder, buffer, empty);
        });
    }

    /// A module-private constant whose address is significant for Java identity.
    ///
    /// @param name local symbol name
    /// @param fields constant struct members in layout order
    /// @return pointer to the immutable struct
    public MemorySegment metadata(String name, MemorySegment... fields) {
        var value = ref("LLVMConstStructInContext", context, array(fields), fields.length, 0);
        var global = ref("LLVMAddGlobal", module, typeOf(value), arena.allocateFrom(name));
        internal(global);
        invoke("LLVMSetInitializer", null, global, value);
        invoke("LLVMSetGlobalConstant", null, global, 1);
        return global;
    }

    public MemorySegment param(MemorySegment function, int index) {
        return ref("LLVMGetParam", function, index);
    }

    public MemorySegment typeOf(MemorySegment value) {
        return ref("LLVMTypeOf", value);
    }

    public MemorySegment arrayType(MemorySegment element, int length) {
        return ref("LLVMArrayType2", element, (long) length);
    }

    public MemorySegment structType(MemorySegment... fields) {
        return ref("LLVMStructTypeInContext", context, array(fields), fields.length, 0);
    }

    public long size(MemorySegment type) {
        return (long) invoke("LLVMABISizeOfType", JAVA_LONG, layout, type);
    }

    public int alignment(MemorySegment type) {
        return (int) invoke("LLVMABIAlignmentOfType", JAVA_INT, layout, type);
    }

    public long offset(MemorySegment type, int field) {
        return (long) invoke("LLVMOffsetOfElement", JAVA_LONG, layout, type, field);
    }

    public MemorySegment block(MemorySegment function, String name) {
        return ref("LLVMAppendBasicBlockInContext", context, function, arena.allocateFrom(name));
    }

    public void position(MemorySegment block) {
        invoke("LLVMPositionBuilderAtEnd", null, builder, block);
    }

    public MemorySegment insertionBlock() {
        return ref("LLVMGetInsertBlock", builder);
    }

    public MemorySegment phi(MemorySegment type) {
        return ref("LLVMBuildPhi", builder, type, empty);
    }

    public void incoming(MemorySegment phi, MemorySegment value, MemorySegment block) {
        invoke("LLVMAddIncoming", null, phi, arena.allocateFrom(ADDRESS, value), arena.allocateFrom(ADDRESS, block), 1);
    }

    public MemorySegment binary(String op, MemorySegment left, MemorySegment right) {
        String fn = switch (op) {
            case "fadd" -> "FAdd";
            case "fsub" -> "FSub";
            case "fmul" -> "FMul";
            case "fdiv" -> "FDiv";
            case "frem" -> "FRem";
            case "add" -> "Add";
            case "sub" -> "Sub";
            case "mul" -> "Mul";
            case "sdiv" -> "SDiv";
            case "srem" -> "SRem";
            case "and" -> "And";
            case "or" -> "Or";
            case "xor" -> "Xor";
            case "shl" -> "Shl";
            case "lshr" -> "LShr";
            case "ashr" -> "AShr";
            default -> throw new IllegalArgumentException("unsupported LLVM operation " + op);
        };
        return ref("LLVMBuild" + fn, builder, left, right, empty);
    }

    public MemorySegment compare(String op, MemorySegment left, MemorySegment right) {
        int index = PREDICATES.indexOf(op);
        if (index < 0) throw new IllegalArgumentException("unsupported LLVM comparison " + op);
        return ref("LLVMBuildICmp", builder, 32 + index, left, right, empty);
    }

    MemorySegment fneg(MemorySegment value) {
        return ref("LLVMBuildFNeg", builder, value, empty);
    }

    MemorySegment fcmp(String predicate, MemorySegment left, MemorySegment right) {
        int code = switch (predicate) {
            case "ogt" -> 2;
            case "olt" -> 4;
            case "ugt" -> 10;
            case "ult" -> 12;
            default -> throw new IllegalArgumentException("Unsupported floating predicate " + predicate);
        };
        return ref("LLVMBuildFCmp", builder, code, left, right, empty);
    }

    public MemorySegment oneOf(MemorySegment value, int[] codes) {
        var match = zero(i1);
        for (int code : codes) match = binary("or", match, compare("eq", value, constant(i32, code)));
        return match;
    }

    public MemorySegment cast(String op, MemorySegment value, MemorySegment type) {
        String fn = switch (op) {
            case "trunc" -> "LLVMBuildTrunc";
            case "sext" -> "LLVMBuildSExt";
            case "zext" -> "LLVMBuildZExt";
            case "bitcast" -> "LLVMBuildBitCast";
            case "sitofp" -> "LLVMBuildSIToFP";
            case "fpext" -> "LLVMBuildFPExt";
            case "fptrunc" -> "LLVMBuildFPTrunc";
            default -> throw new IllegalArgumentException("unsupported LLVM cast " + op);
        };
        return ref(fn, builder, value, type, empty);
    }

    public MemorySegment select(MemorySegment condition, MemorySegment yes, MemorySegment no) {
        return ref("LLVMBuildSelect", builder, condition, yes, no, empty);
    }

    public MemorySegment constant(MemorySegment type, long bits) {
        if (type.equals(f32) || type.equals(f64))
            return ref("LLVMConstBitCast", constant(type.equals(f32) ? i32 : i64, bits), type);
        return ref("LLVMConstInt", type, bits, 0);
    }

    MemorySegment wideConstant(long... words) {
        var type = ref("LLVMIntTypeInContext", context, words.length * Long.SIZE);
        return ref("LLVMConstIntOfArbitraryPrecision", type, words.length, arena.allocateFrom(JAVA_LONG, words));
    }

    public MemorySegment zero(MemorySegment type) {
        return ref("LLVMConstNull", type);
    }

    public void internal(MemorySegment symbol) {
        invoke("LLVMSetLinkage", null, symbol, LLVM_INTERNAL_LINKAGE);
    }

    private MemorySegment attribute(String name) {
        int kind = (int) invoke("LLVMGetEnumAttributeKindForName", JAVA_INT, arena.allocateFrom(name), (long) name.length());
        if (kind == 0) throw new IllegalArgumentException("Unknown LLVM attribute " + name);
        return ref("LLVMCreateEnumAttribute", context, kind, 0L);
    }

    void attribute(MemorySegment function, String name) {
        invoke("LLVMAddAttributeAtIndex", null, function, -1, attribute(name));
    }

    public MemorySegment stackSlot(MemorySegment type) {
        return ref("LLVMBuildAlloca", builder, type, empty);
    }

    public MemorySegment address(MemorySegment elementType, MemorySegment base, MemorySegment index) {
        return ref("LLVMBuildGEP2", builder, elementType, base, array(index), 1, empty);
    }

    public MemorySegment field(MemorySegment structType, MemorySegment base, int index) {
        return ref("LLVMBuildStructGEP2", builder, structType, base, index, empty);
    }

    public MemorySegment load(MemorySegment type, MemorySegment pointer) {
        return ref("LLVMBuildLoad2", builder, type, pointer, empty);
    }

    public void store(MemorySegment value, MemorySegment pointer) {
        ref("LLVMBuildStore", builder, value, pointer);
    }

    public void storeVolatile(MemorySegment value, MemorySegment pointer) {
        invoke("LLVMSetVolatile", null, ref("LLVMBuildStore", builder, value, pointer), 1);
    }

    /// Force an inline fill so a standalone kernel never imports libc's memset.
    ///
    /// @param pointer start of the writable region
    /// @param bytes constant number of bytes to zero
    public void clear(MemorySegment pointer, long bytes) {
        if (memset == null)
            memset = function("llvm.memset.inline.p0.i64", voidType, ptr, i8, i64, i1);
        // LLVM 21 can merge adjacent nonvolatile fills into an ordinary libc memset at O3.
        call(memset, pointer, zero(i8), constant(i64, bytes), constant(i1, 1));
    }

    private MemorySegment declaration(String name, MemorySegment result, MemorySegment[] arguments) {
        return declarations.computeIfAbsent(name, key -> function(key, result,
                Arrays.stream(arguments).map(this::typeOf).toArray(MemorySegment[]::new)));
    }

    MemorySegment intrinsic(String name, MemorySegment result, MemorySegment... arguments) {
        return call(declaration(name, result, arguments), arguments);
    }

    MemorySegment dllImport(String name, MemorySegment result, MemorySegment... arguments) {
        var target = declaration(name, result, arguments);
        invoke("LLVMSetDLLStorageClass", null, target, 1);
        var instruction = call(target, arguments);
        invoke("LLVMAddCallSiteAttribute", null, instruction, -1, attribute("nobuiltin"));
        return instruction;
    }

    public MemorySegment call(MemorySegment function, MemorySegment... arguments) {
        var type = ref("LLVMGlobalGetValueType", function);
        return ref("LLVMBuildCall2", builder, type, function, array(arguments), arguments.length, empty);
    }

    public MemorySegment external(String name, boolean optional, MemorySegment result, MemorySegment... parameters) {
        if (!((MemorySegment) invoke("LLVMGetNamedFunction", ADDRESS, module, arena.allocateFrom(name))).equals(NULL))
            throw new IllegalArgumentException("Foreign symbol conflicts with module declaration " + name);
        var external = function(name, result, parameters);
        if (optional) invoke("LLVMSetLinkage", null, external, LLVM_EXTERNAL_WEAK_LINKAGE);
        return external;
    }

    public MemorySegment foreignCall(MemorySegment result, MemorySegment address, MemorySegment... arguments) {
        var parameters = Arrays.stream(arguments).map(this::typeOf).toArray(MemorySegment[]::new);
        var type = ref("LLVMFunctionType", result, array(parameters), parameters.length, 0);
        var call = ref("LLVMBuildCall2", builder, type, address, array(arguments), arguments.length, empty);
        invoke("LLVMAddCallSiteAttribute", null, call, -1, attribute("nobuiltin"));
        return call;
    }

    public void callReporter(MemorySegment reporter, MemorySegment... arguments) {
        var parameters = array(ptr, ptr, i32, ptr, ptr);
        var type = ref("LLVMFunctionType", voidType, parameters, 5, 0);
        ref("LLVMBuildCall2", builder, type, reporter, array(arguments), arguments.length, empty);
    }

    public void ret(MemorySegment value) {
        ref("LLVMBuildRet", builder, value);
    }

    public void branch(MemorySegment block) {
        ref("LLVMBuildBr", builder, block);
    }

    public void branch(MemorySegment condition, MemorySegment yes, MemorySegment no) {
        ref("LLVMBuildCondBr", builder, condition, yes, no);
    }

    public void require(MemorySegment function, MemorySegment condition, int failureStatus) {
        require(function, condition, () -> ret(constant(i32, failureStatus)));
    }

    /// The failure emitter must terminate its path. Continue building in the success block.
    ///
    /// @param function enclosing LLVM function
    /// @param condition true on the success edge
    /// @param fail emits the false edge
    public void require(MemorySegment function, MemorySegment condition, Runnable fail) {
        var success = block(function, "ok");
        var failure = block(function, "failed");
        branch(condition, success, failure);
        position(failure);
        fail.run();
        position(success);
    }

    public MemorySegment switchOn(MemorySegment value, MemorySegment fallback, int cases) {
        return ref("LLVMBuildSwitch", builder, value, fallback, cases);
    }

    public void addCase(MemorySegment instruction, MemorySegment value, MemorySegment block) {
        invoke("LLVMAddCase", null, instruction, value, block);
    }

    /// Verifies and optimizes the module, then writes a new object file.
    ///
    /// @param object destination that must not already exist
    /// @throws IOException if the file cannot be created or written
    public void emit(Path object) throws IOException {
        check("LLVMVerifyModule", module, LLVM_RETURN_STATUS_ACTION);
        optimize();
        check("LLVMVerifyModule", module, LLVM_RETURN_STATUS_ACTION);
        var error = arena.allocate(ADDRESS);
        var result = arena.allocate(ADDRESS);
        int status = (int) invoke("LLVMTargetMachineEmitToMemoryBuffer", JAVA_INT, machine, module,
                LLVM_OBJECT_FILE, error, result);
        checkStatus(status, error);
        var buffer = result.get(ADDRESS, 0);
        try {
            long size = (long) invoke("LLVMGetBufferSize", JAVA_LONG, buffer);
            var bytes = ref("LLVMGetBufferStart", buffer).reinterpret(size);
            Files.write(object, bytes.toArray(JAVA_BYTE), CREATE_NEW);
        } finally {
            invoke("LLVMDisposeMemoryBuffer", null, buffer);
        }
    }

    private void optimize() {
        var options = ref("LLVMCreatePassBuilderOptions");
        try {
            var error = (MemorySegment) invoke("LLVMRunPasses", ADDRESS, module,
                    arena.allocateFrom("default<O3>"), machine, options);
            if (!error.equals(NULL)) {
                var message = ref("LLVMGetErrorMessage", error);
                try {
                    throw new IllegalStateException(read(message));
                } finally {
                    invoke("LLVMDisposeErrorMessage", null, message);
                }
            }
        } finally {
            invoke("LLVMDisposePassBuilderOptions", null, options);
        }
    }

    private void check(String function, MemorySegment first, Object second) {
        var error = arena.allocate(ADDRESS);
        checkStatus((int) invoke(function, JAVA_INT, first, second, error), error);
    }

    private void checkStatus(int status, MemorySegment error) {
        var message = error.get(ADDRESS, 0);
        try {
            if (status != 0) {
                throw new IllegalStateException(message.equals(NULL) ? "LLVM call failed" : read(message));
            }
        } finally {
            if (!message.equals(NULL)) invoke("LLVMDisposeMessage", null, message);
        }
    }

    private static String read(MemorySegment message) {
        return message.reinterpret(Long.MAX_VALUE).getString(0).strip();
    }

    private MemorySegment array(MemorySegment... values) {
        if (values.length == 0) return NULL;
        var array = arena.allocate(ADDRESS, values.length);
        for (int i = 0; i < values.length; i++) array.setAtIndex(ADDRESS, i, values[i]);
        return array;
    }

    private MemorySegment ref(String name, Object... arguments) {
        var result = (MemorySegment) invoke(name, ADDRESS, arguments);
        if (result.equals(NULL)) throw new IllegalStateException(name + " returned null");
        return result;
    }

    private Object invoke(String name, MemoryLayout result, Object... arguments) {
        var handle = handles.computeIfAbsent(name, symbol -> {
            var layouts = new MemoryLayout[arguments.length];
            for (int i = 0; i < arguments.length; i++) {
                layouts[i] = switch (arguments[i]) {
                    case MemorySegment pointer -> ADDRESS;
                    case Integer value -> JAVA_INT;
                    case Long value -> JAVA_LONG;
                    default -> throw new IllegalArgumentException("unknown LLVM carrier in " + symbol);
                };
            }
            var type = result == null ? FunctionDescriptor.ofVoid(layouts) : FunctionDescriptor.of(result, layouts);
            return LINKER.downcallHandle(symbols.find(symbol).orElseThrow(
                    () -> new IllegalStateException("missing LLVM C API function " + symbol)), type);
        });
        try {
            return handle.invokeWithArguments(arguments);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("calling " + name, e);
        }
    }

    @Override
    public void close() {
        if (!arena.scope().isAlive()) return;
        try {
            if (builder != null) invoke("LLVMDisposeBuilder", null, builder);
            if (module != null) invoke("LLVMDisposeModule", null, module);
            if (context != null) invoke("LLVMContextDispose", null, context);
            if (layout != null) invoke("LLVMDisposeTargetData", null, layout);
            if (machine != null) invoke("LLVMDisposeTargetMachine", null, machine);
        } finally {
            arena.close();
        }
    }
}
