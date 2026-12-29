package dev.goldberry.build.publish;

import dev.goldberry.build.natives.NativeTarget;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/// Checks the application plugin and its native archive pins before a Plugin Portal upload.
///
/// Read more: [Cutting a release](https://goldberry.dev/docs/contributing/releasing.html#cutting-a-release).
public final class PortalArtifact {
    private static final String IMPLEMENTATION = "dev.goldberry.gradle.application.GoldberryApplicationPlugin";
    private static final String WEAVER = "dev.goldberry.weaver.WeaverMain";
    private static final String PLUGINS = "META-INF/gradle-plugins/";
    private static final String DESCRIPTOR = PLUGINS + "dev.goldberry.application.properties";
    private static final String ROOT = "dev/goldberry/gradle/";
    private static final Pattern PIN = Pattern.compile("[0-9a-f]{64} {2}(.+)");

    private PortalArtifact() {}

    /// Verifies a local copy of the Central JAR against the selected version and release checksum file.
    /// The caller chooses a numbered release or a snapshot for a local rehearsal.
    public static void verify(Path implementationJar, String version, Path checksums) throws IOException {
        try (var jar = new JarFile(implementationJar.toFile())) {
            var declared = new String(read(jar, ROOT + "version.txt"), StandardCharsets.UTF_8).strip();
            if (!version.equals(declared)) {
                throw new IOException("Expected plugin version.txt to declare " + version);
            }
            var descriptors = jar.stream().map(JarEntry::getName)
                    .filter(path -> path.startsWith(PLUGINS) && path.endsWith(".properties"))
                    .toList();
            if (!descriptors.equals(List.of(DESCRIPTOR))) {
                throw new IOException("Expected " + DESCRIPTOR + " as the only Gradle plugin descriptor.");
            }
            var descriptor = new Properties();
            try (var input = new ByteArrayInputStream(read(jar, DESCRIPTOR))) {
                descriptor.load(input);
            }
            if (!IMPLEMENTATION.equals(descriptor.getProperty("implementation-class"))
                    || !"DECLARED_SUPPORTED".equals(
                            descriptor.getProperty("compatibility.feature.configuration-cache"))) {
                throw new IOException("Expected the application implementation and configuration cache support in "
                        + DESCRIPTOR);
            }
            for (var entryPoint : List.of(IMPLEMENTATION, WEAVER)) {
                var name = entryPoint.replace('.', '/');
                try {
                    var model = ClassFile.of().parse(read(jar, name + ".class"));
                    if (!name.equals(model.thisClass().asInternalName()) || model.majorVersion() != ClassFile.JAVA_25_VERSION) {
                        throw new IOException("Expected a Java 25 class for " + entryPoint);
                    }
                } catch (IllegalArgumentException malformed) {
                    throw new IOException("Invalid class for " + entryPoint, malformed);
                }
            }
            var pins = read(jar, ROOT + "application/archive/SHA256SUMS");
            if (!Arrays.equals(pins, Files.readAllBytes(checksums))) {
                throw new IOException("The plugin's SHA256SUMS differs from the release file.");
            }
            verifyPins(version, pins);
        }
    }

    private static byte[] read(JarFile jar, String name) throws IOException {
        var entry = jar.getJarEntry(name);
        if (entry == null) {
            throw new IOException("Missing plugin JAR entry " + name);
        }
        try (var input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static void verifyPins(String version, byte[] pins) throws IOException {
        var expected = new LinkedHashSet<String>();
        for (var target : NativeTarget.ALL) {
            var prefix = "goldberry-" + version + "-" + target.id();
            expected.add(prefix + "-dynamic.zip");
            if (target.system() != NativeTarget.OperatingSystem.WINDOWS) {
                expected.add(prefix + "-static.zip");
            }
        }
        for (var line : new String(pins, StandardCharsets.UTF_8).lines().toList()) {
            var pin = PIN.matcher(line);
            if (!pin.matches() || !expected.remove(pin.group(1))) {
                throw new IOException("Invalid or repeated entry in SHA256SUMS for " + version);
            }
        }
        if (!expected.isEmpty()) {
            throw new IOException("Missing SHA256SUMS entries for " + expected);
        }
    }
}
