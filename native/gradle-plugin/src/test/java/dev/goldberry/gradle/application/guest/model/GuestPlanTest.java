package dev.goldberry.gradle.application.guest.model;

import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_ARM64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_X64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.MACOS_ARM64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.WINDOWS_X64;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.guest.library.DeclaredNativePlan;

class GuestPlanTest {
    @Test
    void limitsDefaultsToWorkerCandidatesAndDeterminesWhenCpuEmulationIsRequired() {
        for (var host : List.of(LINUX_X64, LINUX_ARM64, MACOS_ARM64)) {
            assertEquals(host, GuestTarget.defaultForHost(host.classifier()).orElseThrow());
        }
        assertTrue(GuestTarget.defaultForHost("windows-x64").isEmpty());
        assertTrue(GuestTarget.defaultForHost("macos-x64").isEmpty());
        assertTrue(WINDOWS_X64.requiresEmulationOn(MACOS_ARM64));
        assertTrue(LINUX_ARM64.requiresEmulationOn(LINUX_X64));
        assertFalse(LINUX_ARM64.requiresEmulationOn(MACOS_ARM64));
        assertFalse(WINDOWS_X64.requiresEmulationOn(LINUX_X64));
    }

    @Test
    void rejectsMixedTargetPlansUnknownSchemasAndRelativeApplicationPaths() {
        var profile = new GuestProfile(LINUX_X64, GuestProfile.DEFAULT_GRAALVM);
        var libraries = DeclaredNativePlan.empty(LINUX_X64);
        var root = new GuestPlan(1, ":", profile, EmulationPolicy.DENY, libraries);
        assertEquals(":nativeCompile", root.compileTask());
        var nested = new GuestPlan(1, ":apps:desktop", profile, EmulationPolicy.DENY, libraries);
        assertEquals(":apps:desktop:nativeCompile", nested.compileTask());
        assertThrows(IllegalArgumentException.class,
                () -> new GuestPlan(1, ":", profile, EmulationPolicy.DENY, DeclaredNativePlan.empty(LINUX_ARM64)));
        assertThrows(IllegalArgumentException.class, () -> new GuestPlan(2, ":", profile, EmulationPolicy.DENY, libraries));
        for (var path : List.of("", "app", ":app:", ":app::desktop", ":app/foo")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new GuestPlan(1, path, profile, EmulationPolicy.DENY, libraries));
        }
        for (var release : List.of("25", "latest", "25.+", "25.0.1-SNAPSHOT", "26.0.0")) {
            assertThrows(IllegalArgumentException.class, () -> new GuestProfile(LINUX_X64, release));
        }
    }
}
