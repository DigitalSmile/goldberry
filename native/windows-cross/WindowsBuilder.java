package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.ModuleTargetAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/// Selects the Win64 FFM calling convention, Windows JDK providers and AMD64 COFF writer.
final class WindowsBuilder {
    // Computing stack maps for FileSystems requires a provider missing from the Linux class path.
    private static final ClassFile CF = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
            ClassHierarchyResolver.of(List.of(), Map.of(ClassDesc.of("sun.nio.fs.WindowsFileSystemProvider"),
                    ClassDesc.of("sun.nio.fs.AbstractFileSystemProvider"))).orElse(ClassHierarchyResolver.defaultResolver())));
    private static final ClassDesc OS = ClassDesc.of("jdk.internal.util.OperatingSystem");

    public static void main(String[] args) throws IOException {
        var out = Path.of(args[0]);
        var target = Path.of(args[1]);
        for (var module : List.of("java.base", "java.prefs", "jdk.net")) {
            try (var jmod = new ZipFile(target.resolve("jmods/" + module + ".jmod").toFile());
                 var host = new ZipFile(Path.of(System.getProperty("java.home"), "jmods", module + ".jmod").toFile())) {
                for (var file : jmod.stream().toList()) {
                    String path = file.getName();
                    if (!path.startsWith("classes/") || !path.endsWith(".class")) continue;
                    String name = path.substring("classes/".length(), path.length() - ".class".length());
                    var original = host.getEntry(path);
                    if (original != null && original.getCrc() == file.getCrc()) continue;
                    byte[] windows = jmod.getInputStream(file).readAllBytes();
                    if (original != null) {
                        switch (name) {
                            case "sun/nio/fs/DefaultFileSystemProvider", "java/nio/file/FileSystems$DefaultFileSystemHolder",
                                 "java/io/DefaultFileSystem", "sun/net/www/protocol/file/Handler",
                                 "java/lang/ProcessImpl", "java/lang/ProcessEnvironment" ->
                                    windows = merge(CF.parse(host.getInputStream(original).readAllBytes()), CF.parse(windows));
                            default -> {
                                if (!name.startsWith("sun/nio/ch/") && !name.startsWith("sun/net/dns/")
                                        && !name.equals("sun/net/PortConfig")
                                        && !name.startsWith("sun/security/provider/NativePRNG")
                                        && !name.equals("sun/security/provider/NativeSeedGenerator")
                                        && !name.equals("sun/nio/fs/DefaultFileTypeDetector")) continue;
                            }
                        }
                    }
                    write(out.resolve(module), name, windows);
                }
            }
        }
        hostAllocation(out, "sun/nio/ch/FileChannelImpl", "sun/nio/ch/FileDispatcherImpl", "sun.nio.ch.UnixFileDispatcherImpl");
        hostAllocation(out, "sun/security/provider/SeedGenerator", "sun/security/provider/NativeSeedGenerator",
                "sun.security.provider.SeedGenerator$URLSeedGenerator");
        prepareProvider(out.resolve("mscapi/classes"));
        captureWindowsErrors(out);
        var format = ClassDesc.of("com.oracle.objectfile.ObjectFile$Format");
        UnixBuilder.replace(out.resolve("objectfile"), "objectfile", "com.oracle.objectfile.ObjectFile",
                "getNativeFormat", format, code -> code.getstatic(format, "PECOFF", format).areturn());
        UnixBuilder.foreignAbi(out.resolve("foreign"), "Win64");
    }

    // HotSpot needs the service descriptor and provider metadata. Only Windows can load the JNI library.
    private static void prepareProvider(Path classes) throws IOException {
        var descriptor = classes.resolve("module-info.class");
        var module = CF.parse(descriptor);
        var platform = module.elementStream().filter(ModuleTargetAttribute.class::isInstance)
                .map(ModuleTargetAttribute.class::cast).findFirst().orElseThrow();
        if (!platform.targetPlatform().equalsString("windows-amd64")) {
            throw new IOException("Expected the Windows x64 SunMSCAPI module");
        }
        Files.write(descriptor, CF.transformClass(module, ClassTransform.dropping(ModuleTargetAttribute.class::isInstance)));
        var path = classes.resolve("sun/security/mscapi/SunMSCAPI.class");
        var provider = CF.parse(path);
        Files.write(path, CF.transformClass(provider, ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString("<clinit>"), (code, element) -> {
                    if (element instanceof InvokeInstruction call && call.owner().equals(provider.thisClass())
                            && call.name().equalsString("loadLibrary")) {
                        code.invokestatic(OS, "isWindows", MethodTypeDesc.of(ConstantDescs.CD_boolean))
                                .ifThen(branch -> branch.with(call));
                    } else {
                        code.with(element);
                    }
                })));
    }

    // Native Image folds both the OS test and the JDK's capture masks in the builder JVM.
    private static void captureWindowsErrors(Path out) throws IOException {
        UnixBuilder.replace(out.resolve("foreign"), "svm-foreign", "com.oracle.svm.core.foreign.ForeignFunctionsRuntime",
                "isWindows", ConstantDescs.CD_boolean, code -> code.iconst_1().ireturn());
        var name = "jdk/internal/foreign/abi/CapturableState";
        try (var input = Object.class.getResourceAsStream("/" + name + ".class")) {
            var state = CF.parse(input.readAllBytes());
            write(out.resolve("java.base"), name, CF.transformClass(state, ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("<clinit>"), (code, element) -> {
                        if (element instanceof InvokeInstruction call && call.owner().asSymbol().equals(OS)
                                && call.name().equalsString("isWindows")) {
                            code.iconst_1();
                        } else {
                            code.with(element);
                        }
                    })));
        }
    }

    private static void write(Path out, String name, byte[] bytes) throws IOException {
        Path path = out.resolve(name + ".class");
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
    }

    // Windows owns the class shape. Keep the host members needed by HotSpot alongside it.
    private static byte[] merge(ClassModel host, ClassModel windows) {
        ClassTransform bodies = (builder, element) -> {
            if (element instanceof NestMembersAttribute) return;
            if (element instanceof MethodModel method && method.code().isPresent()
                    && !method.methodName().equalsString("<init>")) {
                var linux = matching(host, method);
                if (linux != null) {
                    builder.transformMethod(method, UnixBuilder.selectBody(linux.code().orElseThrow(), OS, "isLinux"));
                    return;
                }
            }
            builder.with(element);
        };
        return CF.transformClass(windows, bodies.andThen(ClassTransform.endHandler(builder -> {
            for (var field : host.fields()) {
                if (windows.fields().stream().noneMatch(f -> f.fieldName().equalsString(field.fieldName().stringValue())
                        && f.fieldTypeSymbol().equals(field.fieldTypeSymbol()))) builder.with(field);
            }
            for (var method : host.methods()) {
                if (matching(windows, method) == null) builder.with(method);
            }
            var members = Stream.of(host, windows).flatMap(ClassModel::elementStream)
                    .filter(NestMembersAttribute.class::isInstance).map(NestMembersAttribute.class::cast)
                    .flatMap(n -> n.nestMembers().stream()).map(c -> c.asSymbol()).distinct().toList();
            if (!members.isEmpty()) builder.with(NestMembersAttribute.ofSymbols(members));
        })));
    }

    private static MethodModel matching(ClassModel type, MethodModel method) {
        return type.methods().stream().filter(m -> m.methodName().equalsString(method.methodName().stringValue())
                && m.methodTypeSymbol().equals(method.methodTypeSymbol())).findFirst().orElse(null);
    }

    // The Windows constructors call target JNI. Linux still needs file channels and its own seed source.
    private static void hostAllocation(Path out, String owner, String type, String replacement) throws IOException {
        ClassModel model;
        try (var stream = Object.class.getResourceAsStream("/" + owner + ".class")) {
            model = CF.parse(stream.readAllBytes());
        }
        var unix = ClassDesc.of(replacement);
        var linux = CF.transformClass(model, ClassTransform.transformingMethodBodies((code, e) -> {
            if (e instanceof NewObjectInstruction n && n.className().asInternalName().equals(type)) {
                code.new_(unix);
            } else if (e instanceof InvokeInstruction i && i.owner().asInternalName().equals(type)
                    && i.name().equalsString("<init>")) {
                code.invokespecial(unix, "<init>", i.typeSymbol());
            } else {
                code.with(e);
            }
        }));
        var init = CF.parse(linux).methods().stream()
                .filter(m -> m.methodName().equalsString("<clinit>")).findFirst().orElseThrow();
        write(out.resolve("java.base"), owner, CF.transformClass(model, ClassTransform.transformingMethods(
                m -> m.methodName().equalsString("<clinit>"), UnixBuilder.selectBody(init.code().orElseThrow(), OS, "isLinux"))));
    }
}
