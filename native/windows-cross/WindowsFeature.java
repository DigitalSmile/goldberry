package dev.goldberry.prototype.windows;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.module.ModuleReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Security;
import java.util.Properties;

import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeSystemProperties;

/// Native Image copies these properties and cached fields from the build JVM.
public final class WindowsFeature implements Feature {
    // A patched module reader captures a list of Linux paths. Preserve its original module reference in the image.
    @Override
    public void duringSetup(DuringSetupAccess access) {
        access.registerObjectReplacer(object -> {
            if (!(object instanceof ModuleReference reference)) return object;
            try {
                var type = reference.getClass();
                if (!type.getName().equals("jdk.internal.module.ModuleReferenceImpl")
                        || !(boolean) type.getMethod("isPatched").invoke(reference)) return object;
                var reader = type.getDeclaredField("readerSupplier");
                reader.setAccessible(true);
                var supplier = reader.get(reference);
                for (var field : supplier.getClass().getDeclaredFields()) {
                    if (field.getType() == ModuleReference.class) {
                        field.setAccessible(true);
                        return (ModuleReference) field.get(supplier);
                    }
                }
                throw new IllegalStateException("Missing original module reference for " + reference);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        RuntimeSystemProperties.register("file.separator", "\\");
        RuntimeSystemProperties.register("path.separator", ";");
        RuntimeSystemProperties.register("line.separator", "\r\n");
        try {
            access.registerFieldValueTransformer(File.class.getField("separator"), (_, _) -> "\\");
            access.registerFieldValueTransformer(File.class.getField("separatorChar"), (_, _) -> '\\');
            access.registerFieldValueTransformer(File.class.getField("pathSeparator"), (_, _) -> ";");
            access.registerFieldValueTransformer(File.class.getField("pathSeparatorChar"), (_, _) -> ';');
            access.registerFieldValueTransformer(System.class.getDeclaredField("lineSeparator"), (_, _) -> "\r\n");
            var target = new Properties();
            try (var input = Files.newInputStream(Path.of(System.getProperty("goldberry.windows.security")))) {
                target.load(input);
            }
            for (var field : new String[]{"props", "initialSecurityProperties"}) {
                access.registerFieldValueTransformer(Security.class.getDeclaredField(field), (_, original) -> {
                    var copy = (Properties) ((Properties) original).clone();
                    var key = "securerandom.strongAlgorithms";
                    copy.setProperty(key, target.getProperty(key));
                    return copy;
                });
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }
}
