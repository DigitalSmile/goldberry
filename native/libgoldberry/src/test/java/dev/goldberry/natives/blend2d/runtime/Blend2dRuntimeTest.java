package dev.goldberry.natives.blend2d.runtime;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.NativeLibraryRequirement;

class Blend2dRuntimeTest {

    @Test
    @DisplayName("Blend2D reports which build is linked in")
    void versionIsReported() {
        NativeLibraryRequirement.enforce();
        var version = Blend2dRuntime.get().version();

        assertTrue(version.major() >= 0, "a major version");
        assertTrue(
                version.minor() > 0 || version.patch() > 0 || version.major() > 0,
                () -> "a version that is not all zeros, but got " + version);
        assertTrue(!version.compiler().isBlank(), () -> "a compiler string, but got " + version);
    }
}
