package dev.goldberry.gradle.application.guest.library;

import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_ARM64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_X64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.WINDOWS_X64;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DeclaredNativePlanTest {
    private static final String CODEC_MODULE = "com.acme:codec-native:2.4.1:linux-arm64@zip";
    private static final NativeVariant LOCAL =
            new NativeVariant(new NativeSource.Local("native/linux/x64"), "libcodec.so");

    @Test
    void selectsByGuestAndSkipsOnlyExplicitlyRestrictedLibraries() {
        var archive = new NativeVariant(
                new NativeSource.Module(CODEC_MODULE, List.of("lib/**"), "lib/"), "libcodec.so");
        var codec = new RuntimeLibrary("codec", Set.of(), Map.of(LINUX_X64, LOCAL, LINUX_ARM64, archive));
        var linux = new RuntimeLibrary("support", Set.of(LINUX_X64), Map.of(LINUX_X64, LOCAL));
        var libraries = List.of(linux, codec);
        assertEquals(Map.of("codec", archive), DeclaredNativePlan.select(LINUX_ARM64, libraries).libraries());
        assertEquals(List.of("codec", "support"),
                List.copyOf(DeclaredNativePlan.select(LINUX_X64, libraries).libraries().keySet()));
        assertEquals(DeclaredNativePlan.empty(WINDOWS_X64), DeclaredNativePlan.select(WINDOWS_X64, List.of(linux)));

        var failure = assertThrows(IllegalArgumentException.class,
                () -> DeclaredNativePlan.select(WINDOWS_X64, libraries));
        assertTrue(failure.getMessage().contains("codec"));
        assertTrue(failure.getMessage().contains("windows-x64"));
        assertThrows(IllegalArgumentException.class, () -> DeclaredNativePlan.select(LINUX_X64, List.of(codec, codec)));
    }

    @Test
    void freezesThePendingGuestProducerAndNormalizesItsPrefix() {
        var includes = new ArrayList<>(List.of("out/lib/**", "out/share/*.bin"));
        var source = new NativeSource.GuestTask(":codec:installNative", includes, "out/");
        var variant = new NativeVariant(source, "lib/libcodec.so");
        var variants = new HashMap<>(Map.of(LINUX_X64, variant));
        var codec = new RuntimeLibrary("codec", Set.of(), variants);
        includes.clear();
        variants.clear();

        var plan = DeclaredNativePlan.select(LINUX_X64, List.of(codec));
        var expected = new NativeSource.GuestTask(
                ":codec:installNative", List.of("out/lib/**", "out/share/*.bin"), "out");
        assertEquals(expected, plan.libraries().get("codec").source());
        assertThrows(UnsupportedOperationException.class, () -> plan.libraries().clear());
        assertThrows(UnsupportedOperationException.class, () -> source.includes().clear());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/lib", "C:/lib", "../lib", "lib/../x", "lib\\x", "lib//x", "lib/./x", "lib/NUL.dll"})
    void rejectsUnsafePathsBeforeDispatch(String path) {
        assertThrows(IllegalArgumentException.class, () -> new NativeVariant(LOCAL.source(), path));
        assertThrows(IllegalArgumentException.class, () -> new NativeSource.Local(path));
        assertThrows(IllegalArgumentException.class, () -> new NativeSource.Module(CODEC_MODULE, List.of(path), ""));
        if (path.isEmpty()) {
            assertEquals("", new NativeSource.GuestTask(":build", List.of(), path).stripPrefix());
        } else {
            assertThrows(IllegalArgumentException.class, () -> new NativeSource.GuestTask(":build", List.of(), path));
        }
    }

    @Test
    void rejectsAmbiguousOrInvalidSourceDeclarations() {
        assertThrows(IllegalArgumentException.class, () -> new RuntimeLibrary("../codec", Set.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new NativeSource.Module("com.acme:codec:1", List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new NativeSource.GuestTask(":build", List.of(), "/"));
        for (var task : List.of("codec:build", ":", ":codec:", ":codec::build", ":../codec:build")) {
            assertThrows(IllegalArgumentException.class, () -> new NativeSource.GuestTask(task, List.of(), ""));
        }
    }
}
