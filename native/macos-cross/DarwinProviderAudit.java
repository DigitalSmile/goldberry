package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// Checks the compiled image substitutions without loading them into the host JVM.
/// The substitutions are intentionally straight-line. Reject unexpected control
/// flow instead of treating the presence of a target class name as evidence.
final class DarwinProviderAudit {
    private static final String PACKAGE = "dev/goldberry/prototype/";
    private static final String SELECTOR = "DarwinProviders.SELECTOR:" + type("SelectorImpl");
    private final Path classes;
    private final List<String> checked = new ArrayList<>();

    private DarwinProviderAudit(Path substitutions) {
        classes = substitutions.resolve(PACKAGE);
    }

    static List<String> verify(Path substitutions) throws IOException {
        var audit = new DarwinProviderAudit(substitutions);
        audit.verifyPlatform();
        audit.verifyProviders();
        return List.copyOf(audit.checked);
    }

    private void verifyPlatform() throws IOException {
        var os = target("DarwinOS", "jdk.internal.util.OperatingSystem");
        current(os, "MACOS");
        check(os, "isMacOS", "()Z", true, "1", "IRETURN");
        check(os, "isLinux", "()Z", true, "0", "IRETURN");
        var arch = target("DarwinArchitecture", "jdk.internal.util.Architecture");
        current(arch, "AARCH64");
        check(arch, "isAARCH64", "()Z", true, "1", "IRETURN");
        check(arch, "isX64", "()Z", true, "0", "IRETURN");
        current(target("DarwinCABI", "jdk.internal.foreign.CABI"), "MAC_OS_AARCH_64");
        // The Linux C locale otherwise persists as ASCII in the Darwin image.
        var register = "INVOKESTATIC org/graalvm/nativeimage/hosted/RuntimeSystemProperties.register"
                + "(Ljava/lang/String;Ljava/lang/String;)V";
        check(read("DarwinProviders$FileNames"), "beforeAnalysis",
                "(Lorg/graalvm/nativeimage/hosted/Feature$BeforeAnalysisAccess;)V", false,
                "sun.jnu.encoding", "UTF-8", register, "native.encoding", "UTF-8", register, "RETURN");
    }

    private void verifyProviders() throws IOException {
        var linker = target("MacLinker", "jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker");
        method(linker, "getInstance", "()" + type("MacLinker"), true, "Alias");
        check(target("TargetLinker", "jdk.internal.foreign.abi.SharedUtils"), "getSystemLinker",
                "()Ljava/lang/foreign/Linker;", true, "INVOKESTATIC MacLinker.getInstance()" + type("MacLinker"),
                "CHECKCAST java/lang/foreign/Linker", "ARETURN");

        target("UnixProvider", "sun.nio.fs.UnixFileSystemProvider");
        constructor("MacProvider", "sun.nio.fs.MacOSXFileSystemProvider", "()V");
        check(target("TargetDefaultFiles", "sun.nio.fs.DefaultFileSystemProvider"), "create",
                "()" + type("UnixProvider"), true, "NEW MacProvider", "DUP",
                "INVOKESPECIAL MacProvider.<init>()V", "CHECKCAST UnixProvider", "ARETURN");
        constructor("BsdAsync", "sun.nio.ch.BsdAsynchronousChannelProvider", "()V");
        check(target("TargetAsync", "sun.nio.ch.DefaultAsynchronousChannelProvider"), "create",
                "()Ljava/nio/channels/spi/AsynchronousChannelProvider;", true, "NEW BsdAsync", "DUP",
                "INVOKESPECIAL BsdAsync.<init>()V", "CHECKCAST java/nio/channels/spi/AsynchronousChannelProvider",
                "ARETURN");

        target("SelectorImpl", "sun.nio.ch.SelectorProviderImpl");
        constructor("KQueueProvider", "sun.nio.ch.KQueueSelectorProvider", "()V");
        var providers = read("DarwinProviders");
        if (providers.fields().stream().noneMatch(f -> f.fieldName().equalsString("SELECTOR")
                && f.fieldType().equalsString(type("SelectorImpl")) && f.flags().has(AccessFlag.STATIC)
                && f.flags().has(AccessFlag.FINAL))) {
            throw drift(SELECTOR);
        }
        check(providers, "<clinit>", "()V", true, "NEW KQueueProvider", "DUP",
                "INVOKESPECIAL KQueueProvider.<init>()V", "CHECKCAST SelectorImpl", "PUTSTATIC " + SELECTOR, "RETURN");
        check(target("TargetSelector", "sun.nio.ch.DefaultSelectorProvider"), "get",
                "()" + type("SelectorImpl"), true, "GETSTATIC " + SELECTOR, "ARETURN");
        check(target("TargetSelectorLookup", "java.nio.channels.spi.SelectorProvider"), "provider",
                "()Ljava/nio/channels/spi/SelectorProvider;", true, "GETSTATIC " + SELECTOR,
                "CHECKCAST java/nio/channels/spi/SelectorProvider", "ARETURN");

        target("Poller", "sun.nio.ch.Poller");
        constructor("KQueuePoller", "sun.nio.ch.KQueuePoller", "(ZZ)V");
        var pollers = target("TargetPollers", "sun.nio.ch.DefaultPollerProvider");
        for (boolean read : new boolean[]{true, false}) {
            check(pollers, read ? "readPoller" : "writePoller", "(Z)" + type("Poller"), false,
                    "NEW KQueuePoller", "DUP", "INT local 1", read ? "1" : "0",
                    "INVOKESPECIAL KQueuePoller.<init>(ZZ)V", "CHECKCAST Poller", "ARETURN");
        }
    }

    private void current(ClassModel model, String field) {
        String name = shortName(model.thisClass());
        var alias = model.fields().stream().filter(f -> f.fieldName().equalsString(field)
                && f.fieldType().equalsString(type(name)) && f.flags().has(AccessFlag.STATIC)).findFirst()
                .orElseThrow(() -> drift(name + "." + field));
        annotation(alias, "Alias", name + "." + field);
        check(model, "current", "()" + type(name), true, "GETSTATIC " + name + "." + field + ":" + type(name),
                "ARETURN");
    }

    private void constructor(String name, String target, String descriptor) throws IOException {
        method(target(name, target), "<init>", descriptor, false, "Alias");
    }

    private ClassModel read(String name) throws IOException {
        var model = ClassFile.of().parse(classes.resolve(name + ".class"));
        if (!model.thisClass().asInternalName().equals(PACKAGE + name)) {
            throw drift(name);
        }
        return model;
    }

    private ClassModel target(String name, String expected) throws IOException {
        var model = read(name);
        var binding = annotation(model, "TargetClass", name).elements();
        if (binding.size() != 1) {
            throw drift(name + " expected target " + expected);
        }
        var element = binding.getFirst();
        boolean matches = switch (element.value()) {
            case AnnotationValue.OfString s ->
                    element.name().equalsString("className") && expected.equals(s.stringValue());
            case AnnotationValue.OfClass c ->
                    element.name().equalsString("value") && ClassDesc.of(expected).equals(c.classSymbol());
            default -> false;
        };
        if (!matches) {
            throw drift(name + " expected target " + expected);
        }
        return model;
    }

    private static Annotation annotation(AttributedElement element, String name, String id) {
        var annotations = element.findAttribute(Attributes.runtimeVisibleAnnotations())
                .orElseThrow(() -> drift(id + " missing @" + name)).annotations();
        if (annotations.size() != 1 || !annotations.getFirst().className()
                .equalsString("Lcom/oracle/svm/core/annotate/" + name + ";")) {
            throw drift(id + " expected @" + name);
        }
        return annotations.getFirst();
    }

    private static MethodModel method(ClassModel owner, String name, String descriptor,
                                      boolean isStatic, String marker) {
        String id = shortName(owner.thisClass()) + "." + name + descriptor;
        var method = owner.methods().stream().filter(m -> m.methodName().equalsString(name)
                && m.methodType().equalsString(descriptor) && m.flags().has(AccessFlag.STATIC) == isStatic)
                .findFirst().orElseThrow(() -> drift(id));
        if (marker != null) {
            annotation(method, marker, id);
        }
        return method;
    }

    private void check(ClassModel owner, String name, String descriptor, boolean isStatic, String... expected) {
        String id = shortName(owner.thisClass()) + "." + name;
        var method = method(owner, name, descriptor, isStatic, switch (name) {
            case "<clinit>", "beforeAnalysis" -> null;
            default -> "Substitute";
        });
        var body = method.code().orElseThrow(() -> drift(id));
        var actual = body.elementStream().filter(Instruction.class::isInstance).map(Instruction.class::cast)
                .map(DarwinProviderAudit::operation).toList();
        if (!body.exceptionHandlers().isEmpty() || !actual.equals(List.of(expected))) {
            throw drift(id + " expected " + List.of(expected) + ", found " + actual);
        }
        checked.add(id);
    }

    // Resolve symbolic operands and ignore debug metadata, constant pool indices and constant encodings.
    private static String operation(Instruction instruction) {
        String op = instruction.opcode().name();
        return switch (instruction) {
            case ConstantInstruction c -> c.constantValue().toString();
            case LoadInstruction load -> load.typeKind() + " local " + load.slot();
            case FieldInstruction f -> op + " " + shortName(f.owner()) + "." + f.name() + ":" + f.type();
            case InvokeInstruction i -> op + " " + shortName(i.owner()) + "." + i.name() + i.type();
            case NewObjectInstruction n -> op + " " + shortName(n.className());
            case TypeCheckInstruction t -> op + " " + shortName(t.type());
            default -> op;
        };
    }

    private static String shortName(ClassEntry entry) {
        String name = entry.asInternalName();
        if (name.startsWith(PACKAGE) && name.lastIndexOf('/') == PACKAGE.length() - 1) {
            return name.substring(PACKAGE.length());
        }
        return name.indexOf('/') < 0 ? "/" + name : name;
    }

    private static String type(String name) {
        return "L" + PACKAGE + name + ";";
    }

    private static IllegalStateException drift(String detail) {
        return new IllegalStateException("Darwin provider drift: " + detail);
    }
}
