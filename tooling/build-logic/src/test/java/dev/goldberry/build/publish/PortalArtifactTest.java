package dev.goldberry.build.publish;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalArtifactTest {
    private static final String ID = "META-INF/gradle-plugins/dev.goldberry.application.properties";
    private static final String CLASS = "dev.goldberry.gradle.application.GoldberryApplicationPlugin";
    private static final String BINARY = CLASS.replace('.', '/') + ".class";
    private static final String WEAVER = "dev/goldberry/weaver/WeaverMain.class";
    private static final String VERSION = "dev/goldberry/gradle/version.txt";
    private static final String SUMS = "dev/goldberry/gradle/application/archive/SHA256SUMS";
    private static final String DESCRIPTOR = "implementation-class=" + CLASS
            + "\ncompatibility.feature.configuration-cache=DECLARED_SUPPORTED\n";
    private static final String RELEASE = "2026.4.1";

    @TempDir Path directory;

    @ParameterizedTest
    @ValueSource(strings = {RELEASE, "2026.4-SNAPSHOT"})
    void acceptsMatchingPinsAndOnlyTheApplicationDescriptor(String version) throws IOException {
        verify(plugin(version), version, pins(version));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev.goldberry.weave", "org.example.other"})
    void rejectsAdditionalPluginDescriptors(String pluginId) {
        var entries = plugin(RELEASE);
        entries.put("META-INF/gradle-plugins/" + pluginId + ".properties", DESCRIPTOR.getBytes(UTF_8));
        var error = assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE)));
        assertTrue(error.getMessage().contains("only Gradle plugin descriptor"));
    }

    @ParameterizedTest
    @ValueSource(strings = {VERSION, ID, "dev/goldberry/gradle/application/GoldberryApplicationPlugin.class", WEAVER, SUMS})
    void identifiesMissingEntries(String missing) {
        var entries = plugin(RELEASE);
        entries.remove(missing);
        var error = assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE)));
        assertTrue(error.getMessage().contains(missing));
    }

    @Test
    void rejectsStaleVersionOrAChangedReleaseFile() {
        var entries = plugin(RELEASE);
        assertThrows(IOException.class, () -> verify(entries, "2026.4", pins(RELEASE)));
        assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE).replace("\n", "\r\n")));
    }

    @ParameterizedTest
    @MethodSource("invalidDescriptors")
    void requiresTheApplicationAndDeclaredCacheSupport(String descriptor) {
        var entries = plugin(RELEASE);
        entries.put(ID, descriptor.getBytes(UTF_8));
        assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE)));
    }

    private static List<String> invalidDescriptors() {
        return List.of("implementation-class=" + CLASS,
                DESCRIPTOR.replace("DECLARED_SUPPORTED", "DECLARED_UNSUPPORTED"),
                DESCRIPTOR.replace(CLASS, "dev.goldberry.gradle.weave.WeavePlugin"));
    }

    @Test
    void rejectsARenamedClass() {
        var entries = plugin(RELEASE);
        entries.put(BINARY, ClassFile.of().build(ClassDesc.of("Unrelated"), _ -> {}));
        assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE)));
    }

    @Test
    void rejectsAnOlderWeaver() {
        var entries = plugin(RELEASE);
        entries.put(WEAVER, ClassFile.of().build(ClassDesc.of("dev.goldberry.weaver.WeaverMain"),
                builder -> builder.withVersion(ClassFile.JAVA_17_VERSION, 0)));
        var error = assertThrows(IOException.class, () -> verify(entries, RELEASE, pins(RELEASE)));
        assertTrue(error.getMessage().contains("Java 25"));
    }

    @ParameterizedTest
    @MethodSource("invalidPins")
    void rejectsInvalidManifestEvenWhenBothCopiesAgree(String pins) {
        var entries = plugin(RELEASE);
        entries.put(SUMS, pins.getBytes(UTF_8));
        var error = assertThrows(IOException.class, () -> verify(entries, RELEASE, pins));
        assertTrue(error.getMessage().contains("SHA256SUMS"));
    }

    private static List<String> invalidPins() {
        var valid = pins(RELEASE);
        return List.of(valid.substring(valid.indexOf('\n') + 1), valid + valid, pins("2026.4"),
                valid.replace("windows-x64-dynamic", "windows-x64-static"), "z" + valid.substring(1),
                valid.substring(1), valid.replace("  goldberry", "  ../goldberry"),
                valid.replace("  goldberry", " goldberry"), valid.replace("  goldberry", "   goldberry"),
                valid.replace("  goldberry", "\t\tgoldberry"));
    }

    private static String pins(String version) {
        var text = new StringBuilder();
        for (var variant : List.of("linux-x64-dynamic", "linux-x64-static", "linux-aarch64-dynamic",
                "linux-aarch64-static", "macos-aarch64-dynamic", "macos-aarch64-static", "windows-x64-dynamic")) {
            text.append("a".repeat(64)).append("  goldberry-").append(version).append('-')
                    .append(variant).append(".zip\n");
        }
        return text.toString();
    }

    private static Map<String, byte[]> plugin(String version) {
        var entries = new HashMap<String, byte[]>();
        entries.put(VERSION, (version + "\n").getBytes(UTF_8));
        entries.put(ID, DESCRIPTOR.getBytes(UTF_8));
        entries.put(BINARY, ClassFile.of().build(ClassDesc.of(CLASS), _ -> {}));
        entries.put(WEAVER, ClassFile.of().build(ClassDesc.of("dev.goldberry.weaver.WeaverMain"), _ -> {}));
        entries.put(SUMS, pins(version).getBytes(UTF_8));
        return entries;
    }

    private void verify(Map<String, byte[]> entries, String version, String checksums) throws IOException {
        var file = directory.resolve("plugin.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(file))) {
            for (var entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        PortalArtifact.verify(file, version, Files.writeString(directory.resolve("SHA256SUMS"), checksums));
    }
}
