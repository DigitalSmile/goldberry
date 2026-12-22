package dev.goldberry.prototype.unix;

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

/// Replaces values Native Image takes from the Windows JVM during hosted analysis.
/// The private compiler uses the target provider order and the host's entropy source.
public final class UnixFeature implements Feature {
    @Override
    public void duringSetup(DuringSetupAccess access) {
        if (Security.getProvider("SunMSCAPI") != null) {
            throw new IllegalStateException("SunMSCAPI is active in the Unix builder. Check the provider overlay.");
        }
        access.registerObjectReplacer(UnixFeature::unpatchedModule);
    }

    // A patched module reader captures a list of Windows paths. Its original
    // reference describes the module without retaining the private builder.
    private static Object unpatchedModule(Object value) {
        if (!(value instanceof ModuleReference reference)) return value;
        try {
            var type = reference.getClass();
            if (!type.getName().equals("jdk.internal.module.ModuleReferenceImpl")
                    || !(boolean) type.getMethod("isPatched").invoke(reference)) return reference;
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
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        RuntimeSystemProperties.register("file.separator", "/");
        RuntimeSystemProperties.register("path.separator", ":");
        RuntimeSystemProperties.register("line.separator", "\n");
        // UnixPath encodes file names with a default captured from the builder.
        // A Windows code page cannot represent every name in a UTF-8 deployment.
        RuntimeSystemProperties.register("sun.jnu.encoding", "UTF-8");
        RuntimeSystemProperties.register("native.encoding", "UTF-8");
        try {
            access.registerFieldValueTransformer(File.class.getField("separator"), (_, _) -> "/");
            access.registerFieldValueTransformer(File.class.getField("separatorChar"), (_, _) -> '/');
            access.registerFieldValueTransformer(File.class.getField("pathSeparator"), (_, _) -> ":");
            access.registerFieldValueTransformer(File.class.getField("pathSeparatorChar"), (_, _) -> ':');
            access.registerFieldValueTransformer(System.class.getDeclaredField("lineSeparator"), (_, _) -> "\n");
            var target = new Properties();
            try (var input = Files.newInputStream(Path.of(System.getProperty("goldberry.unix.security")))) {
                target.load(input);
            }
            for (var field : new String[]{"props", "initialSecurityProperties"}) {
                access.registerFieldValueTransformer(Security.class.getDeclaredField(field),
                        (_, original) -> providers((Properties) original, target));
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (NoSuchFieldException failure) {
            throw new IllegalStateException(failure);
        }
    }

    // The provider lists differ in length, and Unix uses a different strong random source.
    static Properties providers(Properties host, Properties target) {
        var copy = (Properties) host.clone();
        copy.stringPropertyNames().stream().filter(UnixFeature::platformSetting).forEach(copy::remove);
        target.stringPropertyNames().stream().filter(UnixFeature::platformSetting)
                .forEach(key -> copy.setProperty(key, target.getProperty(key)));
        return copy;
    }

    private static boolean platformSetting(String key) {
        return key.startsWith("security.provider.") || key.equals("securerandom.strongAlgorithms");
    }
}
