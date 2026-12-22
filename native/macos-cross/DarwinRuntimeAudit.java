package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

/// Compares the actual patched classes to independent host and target inputs.
/// All class files are read as data. No target class is loaded on the host.
final class DarwinRuntimeAudit {
    private static final ClassFile CF = ClassFile.of(ClassFile.DebugElementsOption.DROP_DEBUG,
            ClassFile.LineNumbersOption.DROP_LINE_NUMBERS, ClassFile.StackMapsOption.DROP_STACK_MAPS);
    private static final String POLLERS = "sun/nio/ch/DefaultPollerProvider";
    private static final String PARENT = "sun/nio/ch/PollerProvider";

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[1]);
        var verified = new ArrayList<String>();
        try (var target = new ZipFile(args[0])) {
            var constants = read(target, "sun/nio/fs/UnixConstants");
            var flags = new ArrayList<String>();
            for (String key : List.of("O_APPEND", "O_TRUNC")) {
                var value = constants.fields().stream().filter(f -> f.fieldName().equalsString(key))
                        .findFirst().orElseThrow().findAttribute(Attributes.constantValue()).orElseThrow();
                flags.add(key + "=" + (Integer) value.constant().constantValue());
            }
            Files.write(out.resolve("target-flags.txt"), flags);
            if (args.length == 4 && args[3].equals("windows-x64")) {
                // These Unix and kqueue classes are absent on Windows. The patch must carry
                // their exact Darwin implementations, including the inlined open flags.
                // The shared Windows host test checks the merged dispatch and host behavior.
                var methods = List.of("sun/nio/fs/UnixConstants", "sun/nio/fs/UnixChannelFactory");
                var providers = List.of("sun/nio/fs/MacOSXFileSystemProvider", "sun/nio/ch/KQueuePoller",
                        "sun/nio/ch/KQueueSelectorProvider", "sun/nio/ch/BsdAsynchronousChannelProvider");
                Files.write(out.resolve("audited-methods.txt"), verifyCopies(target, out.resolve("java.base"), methods));
                Files.write(out.resolve("audited-providers.txt"), verifyCopies(target, out.resolve("java.base"), providers));
                return;
            }
            // Discover differences from the JDK pair, independently of the
            // builder's replacement list and its integer-constant heuristic.
            for (var file : target.stream().toList()) {
                String entry = file.getName();
                if (!entry.endsWith(".class") || !entry.startsWith("classes/")) {
                    continue;
                }
                String name = entry.substring(8, entry.length() - 6);
                if (!name.startsWith("sun/nio/fs/Unix") && !name.equals(POLLERS)
                        && !name.equals("sun/nio/ch/SocketOptionRegistry$LazyInitialization")) {
                    continue;
                }
                try (var stream = Object.class.getResourceAsStream("/" + name + ".class");
                     var input = target.getInputStream(file)) {
                    if (stream == null) {
                        throw new IllegalStateException("Missing host class for runtime check: " + name);
                    }
                    byte[] host = stream.readAllBytes();
                    byte[] mac = input.readAllBytes();
                    Path path = out.resolve("java.base").resolve(name + ".class");
                    if (Arrays.equals(host, mac) && !Files.exists(path)) {
                        continue;
                    }
                    verify(CF.parse(host), CF.parse(mac), name.equals(POLLERS) ? read(target, PARENT) : null,
                            Files.exists(path) ? CF.parse(path) : CF.parse(host), verified);
                }
            }
        }
        Files.write(out.resolve("audited-methods.txt"), verified);
        Files.write(out.resolve("audited-providers.txt"), DarwinProviderAudit.verify(Path.of(args[2])));
    }

    static List<String> verifyCopies(ZipFile target, Path patch, List<String> classes) throws IOException {
        var verified = new ArrayList<String>();
        for (var name : classes) {
            var entry = target.getEntry("classes/" + name + ".class");
            if (entry == null) throw new IOException("Missing Darwin class " + name);
            var file = patch.resolve(name + ".class");
            try (var stream = target.getInputStream(entry)) {
                if (!Arrays.equals(stream.readAllBytes(), Files.readAllBytes(file))) {
                    throw new IOException("Patched class differs from Darwin JMOD: " + name);
                }
            }
            for (var method : CF.parse(file).methods()) {
                if (method.code().isPresent()) verified.add(name + "." + method.methodName() + method.methodType());
            }
        }
        return verified;
    }

    private static ClassModel read(ZipFile file, String name) throws IOException {
        var entry = file.getEntry("classes/" + name + ".class");
        if (entry == null) {
            throw new IllegalStateException("Missing target class for runtime check: " + name);
        }
        try (var stream = file.getInputStream(entry)) {
            return CF.parse(stream.readAllBytes());
        }
    }

    static void verify(ClassModel host, ClassModel target, ClassModel parent, ClassModel patched, List<String> verified) {
        String owner = host.thisClass().asInternalName();
        if (!target.thisClass().asInternalName().equals(owner) || !patched.thisClass().asInternalName().equals(owner)
                || parent != null && !target.superclass().orElseThrow().asSymbol().equals(parent.thisClass().asSymbol())) {
            throw new IllegalStateException("Wrong class in runtime audit: " + owner);
        }
        for (var original : host.methods()) {
            String name = original.methodName().stringValue();
            if (original.code().isEmpty() || parent != null
                    && !name.equals("defaultReadPollers") && !name.equals("defaultPollerMode")) {
                continue;
            }
            String id = owner + "." + name + original.methodType().stringValue();
            var expected = find(target, original);
            if (expected == null && parent != null) {
                expected = find(parent, original);
            }
            var actual = find(patched, original);
            if (expected == null || actual == null || actual.code().isEmpty() || expected.code().isEmpty()) {
                throw new IllegalStateException("Missing runtime method: " + id);
            }
            byte[] darwin = canonical(expected, 0, Integer.MAX_VALUE);
            byte[] linux = canonical(original, 0, Integer.MAX_VALUE);
            if (Arrays.equals(darwin, linux) && Arrays.equals(darwin, canonical(actual, 0, Integer.MAX_VALUE))) {
                continue;
            }
            var body = (CodeAttribute) actual.code().orElseThrow();
            var prefix = body.elementStream().filter(Instruction.class::isInstance).limit(2).toList();
            if (prefix.size() != 2 || !(prefix.getFirst() instanceof InvokeInstruction call)
                    || call.opcode() != Opcode.INVOKESTATIC || !call.name().equalsString("isMacOS")
                    || !call.type().equalsString("()Z") || !call.owner().asInternalName().equals("jdk/internal/util/OperatingSystem")
                    || !(prefix.getLast() instanceof BranchInstruction branch) || branch.opcode() != Opcode.IFEQ) {
                throw new IllegalStateException("Missing target dispatch in " + id);
            }
            int split = body.labelToBci(branch.target());
            if (!Arrays.equals(darwin, canonical(actual, call.sizeInBytes() + branch.sizeInBytes(), split))) {
                throw new IllegalStateException("Darwin branch differs from target JMOD: " + id);
            }
            if (!Arrays.equals(linux, canonical(actual, split, body.codeLength()))) {
                throw new IllegalStateException("Compiler branch differs from host JDK: " + id);
            }
            verified.add(id);
        }
    }

    private static MethodModel find(ClassModel type, MethodModel method) {
        return type.methods().stream().filter(m -> m.methodName().equalsString(method.methodName().stringValue())
                && m.methodTypeSymbol().equals(method.methodTypeSymbol())).findFirst().orElse(null);
    }

    // Re-emit one branch as a standalone method with fresh pool indexes and
    // branch offsets. This includes switch cases, resolved calls and handlers.
    // The comparison bytes are never defined or executed as a class.
    private static byte[] canonical(MethodModel method, int start, int end) {
        var body = (CodeAttribute) method.code().orElseThrow();
        return CF.build(ClassDesc.of("Audit"), builder -> builder.withMethodBody(
                method.methodName(), method.methodType(), method.flags().flagsMask(), code -> {
                    int pc = 0;
                    for (var element : body) {
                        if (element instanceof Instruction op) {
                            if (pc >= start && pc < end) {
                                code.with(op);
                            }
                            pc += op.sizeInBytes();
                        } else if (element instanceof LabelTarget && pc >= start && pc <= end) {
                            code.with(element);
                        } else if (element instanceof ExceptionCatch handler) {
                            int from = body.labelToBci(handler.tryStart());
                            if (from >= start && from < end) {
                                if (body.labelToBci(handler.tryEnd()) > end || body.labelToBci(handler.handler()) < start
                                        || body.labelToBci(handler.handler()) >= end) {
                                    throw new IllegalStateException("Exception crosses a runtime dispatch boundary");
                                }
                                code.with(handler);
                            }
                        }
                    }
                }));
    }
}
