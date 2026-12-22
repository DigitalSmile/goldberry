package dev.goldberry.prototype;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.Superclass;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/// Builds a private Windows x64 CE compiler for one Unix target. The JVM executes
/// Windows JNI calls while the image compiler folds the same branches for Unix.
record WindowsHostBuilder(String platform, String abi) {
    private static final ClassDesc OS = ClassDesc.of("jdk.internal.util.OperatingSystem");
    private static final MethodTypeDesc BOOL = MethodTypeDesc.of(ConstantDescs.CD_boolean);

    public static void main(String[] args) throws IOException {
        if (args.length != 3) throw new IllegalArgumentException("Expected patch directory, target jmods and target");
        try (var descriptor = Object.class.getResourceAsStream("/module-info.class")) {
            checkDescriptor(ClassFile.of().parse(descriptor.readAllBytes()), "java.base", "windows-amd64");
        }
        var out = Path.of(args[0]);
        var jmods = Path.of(args[1]);
        forTarget(args[2]).patch(out, Path.of(System.getProperty("java.home"), "jmods"), jmods);
        writeProviders(jmods.resolveSibling("conf/security/java.security"), out.resolve("providers.properties"));
    }

    /// Native Image discovers services from the live JVM before it transforms the image's
    /// security properties. Overlay just the verified target's provider order in that JVM.
    static void writeProviders(Path security, Path output) throws IOException {
        var target = new Properties();
        try (var input = Files.newInputStream(security)) {
            target.load(input);
        }
        var entries = new ArrayList<String>();
        var prefix = "security.provider.";
        for (int index = 1; ; index++) {
            var key = prefix + index;
            var name = target.getProperty(key);
            if (name == null) break;
            if (!name.matches("[A-Za-z0-9]+") || name.equals("SunMSCAPI")) {
                throw new IOException("Invalid Unix provider at " + key + " in " + security);
            }
            entries.add(key + "=" + name);
        }
        if (entries.isEmpty() || entries.size() != target.stringPropertyNames().stream()
                .filter(key -> key.matches("security\\.provider\\.[0-9]+")).count()) {
            throw new IOException("Expected a contiguous Unix provider list in " + security);
        }
        // A single-equals java.security.properties file augments the original policy.
        // ProviderList stops at an empty entry, even when Windows has extra slots.
        entries.add(prefix + (entries.size() + 1) + "=");
        Files.write(output, entries, StandardOpenOption.CREATE_NEW);
    }

    static WindowsHostBuilder forTarget(String target) {
        return switch (target) {
            case "linux-x64" -> new WindowsHostBuilder("linux-amd64", "SysV");
            case "linux-aarch64" -> new WindowsHostBuilder("linux-aarch64", "LinuxAArch64");
            case "macos-aarch64" -> new WindowsHostBuilder(target, "MacOsAArch64");
            default -> throw new IllegalArgumentException("Expected a Unix target, got " + target);
        };
    }

    void patch(Path out, Path host, Path target) throws IOException {
        for (var module : List.of("java.base", "java.prefs", "jdk.net", "jdk.sctp")) {
            try (var windows = new ZipFile(host.resolve(module + ".jmod").toFile());
                 var unix = new ZipFile(target.resolve(module + ".jmod").toFile())) {
                var cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                        hierarchy(unix).orElse(hierarchy(windows)).orElse(ClassHierarchyResolver.defaultResolver()).cached()));
                checkDescriptor(cf.parse(read(windows, "module-info")), module, "windows-amd64");
                checkDescriptor(cf.parse(read(unix, "module-info")), module, platform);
                var dest = Files.createDirectories(out.resolve(module));
                for (var entry : unix.stream().toList()) {
                    var path = entry.getName();
                    if (!path.startsWith("classes/") || !path.endsWith(".class")) continue;
                    var name = path.substring(8, path.length() - 6);
                    if (name.equals("module-info")) continue;
                    var original = windows.getEntry(path);
                    if (original != null && original.getCrc() == entry.getCrc()) continue;
                    var bytes = read(unix, name);
                    if (original != null) {
                        switch (name) {
                            case "java/io/DefaultFileSystem", "java/nio/file/FileSystems$DefaultFileSystemHolder",
                                 "sun/nio/fs/DefaultFileSystemProvider", "sun/nio/fs/DefaultFileTypeDetector",
                                 "sun/nio/ch/FileDispatcherImpl", "sun/nio/ch/FileKey", "sun/nio/ch/NativeThread",
                                 "sun/nio/ch/PipeImpl", "sun/nio/ch/SourceChannelImpl", "sun/nio/ch/SinkChannelImpl",
                                 "sun/nio/ch/SocketDispatcher", "sun/nio/ch/DatagramDispatcher",
                                 "sun/nio/ch/SocketOptionRegistry$LazyInitialization", "sun/net/PortConfig", "sun/net/NetHooks",
                                 "sun/nio/ch/DefaultPollerProvider", "sun/nio/ch/DefaultSelectorProvider",
                                 "sun/nio/ch/DefaultAsynchronousChannelProvider", "sun/nio/ch/UnixDomainSockets",
                                 "sun/nio/ch/UnixDomainSocketsUtil", "sun/net/www/protocol/file/Handler",
                                 "java/lang/ProcessEnvironment", "java/lang/ProcessImpl", "java/lang/ProcessBuilder",
                                 "java/lang/ProcessHandleImpl", "java/net/DefaultInterface", "jdk/internal/loader/ClassLoaderHelper",
                                 "jdk/internal/loader/FileURLMapper", "jdk/internal/platform/SystemMetrics" ->
                                    bytes = merge(cf, cf.parse(read(windows, name)), cf.parse(bytes));
                            case "sun/net/dns/ResolverConfigurationImpl" ->
                                    bytes = merge(cf, windowsResolver(cf, cf.parse(read(windows, name))), cf.parse(bytes));
                            default -> {
                                if (!name.startsWith("sun/nio/ch/") && !name.startsWith("sun/net/dns/")
                                        && !name.startsWith("sun/security/provider/NativePRNG")) continue;
                            }
                        }
                    } else if (name.equals("sun/nio/ch/UnixDispatcher")) {
                        // SocketDispatcher and DatagramDispatcher inherit Unix pre-close and
                        // native initialization on the target. Neither applies to Winsock.
                        bytes = cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethods(
                                m -> m.methodName().equalsString("<clinit>") || m.methodName().equalsString("implPreClose"),
                                (builder, element) -> {
                                    if (element instanceof CodeModel body) {
                                        builder.withCode(code -> {
                                            code.invokestatic(OS, "isWindows", BOOL).ifThen(branch -> branch.return_());
                                            body.forEach(code);
                                        });
                                    } else {
                                        builder.with(element);
                                    }
                                }));
                    }
                    write(dest, name, bytes);
                }
                if (module.equals("java.base")) {
                    seedSource(cf, dest, windows);
                    callState(cf, dest, unix);
                }
            }
        }
        var object = out.resolve("objectfile");
        boolean elf = platform.startsWith("linux-");
        UnixBuilder.objectFormat(object, elf ? "ELF" : "MACH_O");
        if (elf) {
            var machine = ClassDesc.of("com.oracle.objectfile.elf.ELFMachine");
            var cpu = platform.equals("linux-amd64") ? "X86_64" : "AArch64";
            UnixBuilder.replace(object, "objectfile", "com.oracle.objectfile.elf.ELFMachine",
                    "getSystemNativeValue", machine, code -> code.getstatic(machine, cpu, machine).areturn());
        }
        var foreign = out.resolve("foreign");
        UnixBuilder.foreignAbi(foreign, abi);
        UnixBuilder.replace(foreign, "svm-foreign", "com.oracle.svm.core.foreign.ForeignFunctionsRuntime",
                "isWindows", ConstantDescs.CD_boolean, code -> code.iconst_0().ireturn());
    }

    private static void checkDescriptor(ClassModel descriptor, String name, String platform) throws IOException {
        if (descriptor.findAttribute(Attributes.module()).filter(m -> m.moduleName().name().equalsString(name)).isEmpty()
                || descriptor.findAttribute(Attributes.moduleTarget())
                .filter(t -> t.targetPlatform().equalsString(platform)).isEmpty()) {
            throw new IOException("Expected " + platform + " " + name);
        }
    }

    // Stack map computation needs both hierarchies before the JVM has loaded either patch.
    static ClassHierarchyResolver hierarchy(ZipFile jmod) {
        return ClassHierarchyResolver.ofResourceParsing(type -> {
            var descriptor = type.descriptorString();
            var file = jmod.getEntry("classes/" + descriptor.substring(1, descriptor.length() - 1) + ".class");
            try {
                return file == null ? null : jmod.getInputStream(file);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    private static byte[] read(ZipFile jmod, String name) throws IOException {
        var entry = jmod.getEntry("classes/" + name + ".class");
        if (entry == null) throw new IOException("Missing " + name + " in " + jmod.getName());
        try (var stream = jmod.getInputStream(entry)) {
            return stream.readAllBytes();
        }
    }

    private static void write(Path out, String name, byte[] bytes) throws IOException {
        if (!name.matches("[a-zA-Z0-9_$/]+")) throw new IOException("Invalid class name " + name);
        var file = out.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
    }

    private static MethodModel matching(ClassModel model, MethodModel signature) {
        return model.methods().stream().filter(m -> m.methodName().equalsString(signature.methodName().stringValue())
                && m.methodTypeSymbol().equals(signature.methodTypeSymbol())).findFirst().orElse(null);
    }

    // The Windows resolver stores its results in static fields. Unix uses instance
    // fields with the same names and types. Leave the native os_* fields untouched.
    private static ClassModel windowsResolver(ClassFile cf, ClassModel windows) {
        var names = List.of("searchlist", "nameservers");
        ClassTransform declarations = (builder, element) -> {
            if (element instanceof FieldModel field && names.contains(field.fieldName().stringValue())) {
                builder.withField("win$" + field.fieldName(), field.fieldTypeSymbol(), field.flags().flagsMask());
            } else {
                builder.with(element);
            }
        };
        var references = ClassTransform.transformingMethodBodies((code, element) -> {
            if (element instanceof FieldInstruction field && field.owner().equals(windows.thisClass())
                    && names.contains(field.name().stringValue())) {
                var name = "win$" + field.name();
                if (field.opcode() == Opcode.GETSTATIC) code.getstatic(field.owner().asSymbol(), name, field.typeSymbol());
                else code.putstatic(field.owner().asSymbol(), name, field.typeSymbol());
            } else {
                code.with(element);
            }
        });
        return cf.parse(cf.transformClass(windows, declarations.andThen(references)));
    }

    // Keep the Windows process environment's HashMap superclass. The Unix implementation
    // is a static facade and never constructs a ProcessEnvironment.
    private static byte[] merge(ClassFile cf, ClassModel windows, ClassModel unix) {
        var name = unix.thisClass().asInternalName();
        boolean environment = name.equals("java/lang/ProcessEnvironment");
        ClassTransform bodies = (builder, element) -> {
            if (element instanceof NestMembersAttribute) return;
            if (element instanceof Superclass && environment) {
                builder.withSuperclass(windows.superclass().orElseThrow());
                return;
            }
            if (element instanceof MethodModel method && method.code().isPresent()) {
                var original = matching(windows, method);
                if (method.methodName().equalsString("<init>")) {
                    if (name.equals("sun/nio/ch/PipeImpl")) {
                        builder.transformMethod(method, UnixBuilder.selectBody(original.code().orElseThrow(), OS, "isWindows"));
                        return;
                    }
                    if (environment) {
                        builder.with(original);
                        return;
                    }
                } else if (original != null && original.code().isPresent()) {
                    builder.transformMethod(method, UnixBuilder.selectBody(original.code().orElseThrow(), OS, "isWindows"));
                    return;
                } else if (method.methodName().equalsString("<clinit>")) {
                    // In particular Win32 NativeThread has no native init(), and the
                    // Mac's DefaultInterface must never cache the builder's network adapter.
                    builder.withMethodBody("<clinit>", method.methodTypeSymbol(), ClassFile.ACC_STATIC, code -> {
                        code.invokestatic(OS, "isWindows", BOOL).ifThen(branch -> branch.return_());
                        method.code().orElseThrow().forEach(code);
                    });
                    return;
                }
            }
            builder.with(element);
        };
        return cf.transformClass(unix, bodies.andThen(ClassTransform.endHandler(builder -> {
            for (var field : windows.fields()) {
                if (unix.fields().stream().noneMatch(f -> f.fieldName().equalsString(field.fieldName().stringValue())
                        && f.fieldTypeSymbol().equals(field.fieldTypeSymbol()))) builder.with(field);
            }
            for (var method : windows.methods()) {
                if (matching(unix, method) != null) continue;
                var signature = method.methodTypeSymbol();
                if (method.methodName().equalsString("<clinit>")) {
                    builder.withMethodBody("<clinit>", signature, ClassFile.ACC_STATIC, code -> {
                        code.invokestatic(OS, "isWindows", BOOL).ifThen(branch -> method.code().orElseThrow().forEach(branch));
                        code.return_();
                    });
                } else if (method.code().isPresent() && (method.flags().flagsMask() & ClassFile.ACC_STATIC) == 0
                        && (name.equals("sun/nio/ch/FileDispatcherImpl") || name.equals("sun/nio/ch/DefaultPollerProvider")
                        || name.equals("sun/nio/ch/SocketDispatcher") || name.equals("sun/nio/ch/DatagramDispatcher"))) {
                    // Unix inherits read/write operations and the descriptor index from its superclass.
                    builder.withMethodBody(method.methodName(), method.methodType(), method.flags().flagsMask(), code -> {
                        code.invokestatic(OS, "isWindows", BOOL).ifThen(branch -> method.code().orElseThrow().forEach(branch));
                        code.aload(0);
                        for (int i = 0; i < signature.parameterCount(); i++) {
                            code.loadLocal(TypeKind.from(signature.parameterType(i)), code.parameterSlot(i));
                        }
                        code.invokespecial(unix.superclass().orElseThrow().asSymbol(), method.methodName().stringValue(), signature)
                                .return_(TypeKind.from(signature.returnType()));
                    });
                } else {
                    builder.with(method);
                }
            }
            var members = Stream.of(windows, unix).flatMap(ClassModel::elementStream)
                    .filter(NestMembersAttribute.class::isInstance).map(NestMembersAttribute.class::cast)
                    .flatMap(n -> n.nestMembers().stream()).map(c -> c.asSymbol()).distinct().toList();
            if (!members.isEmpty()) builder.with(NestMembersAttribute.ofSymbols(members));
        })));
    }

    // The Unix NativeSeedGenerator only delegates to URLSeedGenerator. Preserve
    // the Windows constructor and its CryptoAPI native method for HotSpot.
    private static void seedSource(ClassFile cf, Path dest, ZipFile windows) throws IOException {
        var name = "sun/security/provider/SeedGenerator";
        var model = cf.parse(read(windows, name));
        var provider = ClassDesc.of("sun.security.provider.NativeSeedGenerator");
        var url = ClassDesc.of("sun.security.provider.SeedGenerator$URLSeedGenerator");
        var unix = cf.transformClass(model, ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString("<clinit>"), (code, part) -> {
            if (part instanceof NewObjectInstruction n && n.className().asSymbol().equals(provider)) {
                code.new_(url);
            } else if (part instanceof InvokeInstruction i && i.owner().asSymbol().equals(provider)
                    && i.name().equalsString("<init>")) {
                code.invokespecial(url, "<init>", i.typeSymbol());
            } else {
                code.with(part);
            }
        }));
        var init = model.methods().stream().filter(m -> m.methodName().equalsString("<clinit>")).findFirst().orElseThrow();
        write(dest, name, cf.transformClass(cf.parse(unix), ClassTransform.transformingMethods(
                m -> m.methodName().equalsString("<clinit>"), UnixBuilder.selectBody(init.code().orElseThrow(), OS, "isWindows"))));
    }

    // Native Image reads these masks at build time. Unix captures errno alone.
    private static void callState(ClassFile cf, Path dest, ZipFile unix) throws IOException {
        var name = "jdk/internal/foreign/abi/CapturableState";
        var model = cf.parse(read(unix, name));
        write(dest, name, cf.transformClass(model, ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("<clinit>"), (code, part) -> {
                    if (part instanceof InvokeInstruction call && call.owner().asSymbol().equals(OS)
                            && call.name().equalsString("isWindows")) {
                        code.iconst_0();
                    } else {
                        code.with(part);
                    }
                })));
    }
}
