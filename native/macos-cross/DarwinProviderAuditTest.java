package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.instruction.ConstantInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/// Mutates private copies of real compiled substitutions. Never runs their code.
final class DarwinProviderAuditTest {
    private static final String PACKAGE = "dev/goldberry/prototype";

    public static void main(String[] args) throws IOException {
        var substitutions = Path.of(args[0]);
        var checked = DarwinProviderAudit.verify(substitutions);
        if (!checked.containsAll(List.of("DarwinOS.isMacOS", "DarwinArchitecture.isAARCH64", "DarwinCABI.current",
                "TargetDefaultFiles.create", "DarwinProviders.<clinit>", "DarwinProviders$FileNames.beforeAnalysis",
                "TargetSelector.get", "TargetSelectorLookup.provider", "TargetLinker.getSystemLinker",
                "TargetPollers.readPoller"))) {
            throw new AssertionError(checked);
        }
        var copy = Files.createTempDirectory("provider-audit-");
        try {
            var dir = Files.createDirectories(copy.resolve(PACKAGE));
            try (var files = Files.list(substitutions.resolve(PACKAGE))) {
                for (var file : files.toList()) {
                    Files.copy(file, dir.resolve(file.getFileName()));
                }
            }
            reject(copy, "DarwinOS", "isMacOS", ClassTransform.transformingMethodBodies(
                    m -> m.methodName().equalsString("isMacOS"), (code, part) -> {
                        if (part instanceof ConstantInstruction) {
                            code.iconst_0();
                        } else {
                            code.with(part);
                        }
                    }));
            reject(copy, "DarwinProviders$FileNames", "beforeAnalysis", ClassTransform.transformingMethodBodies(
                    m -> m.methodName().equalsString("beforeAnalysis"), (code, part) -> {
                        if (part instanceof ConstantInstruction c && "UTF-8".equals(c.constantValue())) {
                            code.ldc("US-ASCII");
                        } else {
                            code.with(part);
                        }
                    }));
            reject(copy, "MacProvider", "MacOSXFileSystemProvider", (builder, part) -> {
                if (part instanceof RuntimeVisibleAnnotationsAttribute annotations) {
                    var name = annotations.annotations().getFirst().classSymbol();
                    builder.with(RuntimeVisibleAnnotationsAttribute.of(Annotation.of(name,
                            AnnotationElement.ofString("className", "sun.nio.fs.LinuxFileSystemProvider"))));
                } else {
                    builder.with(part);
                }
            });
            reject(copy, "TargetSelectorLookup", "Substitute", ClassTransform.transformingMethods(
                    m -> m.methodName().equalsString("provider"),
                    MethodTransform.dropping(RuntimeVisibleAnnotationsAttribute.class::isInstance)));
        } finally {
            try (var files = Files.walk(copy)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void reject(Path copy, String name, String reason, ClassTransform mutate) throws IOException {
        var file = copy.resolve(PACKAGE).resolve(name + ".class");
        var original = Files.readAllBytes(file);
        var cf = ClassFile.of();
        Files.write(file, cf.transformClass(cf.parse(original), mutate));
        try {
            DarwinProviderAudit.verify(copy);
            throw new AssertionError("Accepted changed " + name);
        } catch (IllegalStateException e) {
            if (!e.getMessage().contains(reason)) {
                throw e;
            }
        } finally {
            Files.write(file, original);
        }
    }
}
