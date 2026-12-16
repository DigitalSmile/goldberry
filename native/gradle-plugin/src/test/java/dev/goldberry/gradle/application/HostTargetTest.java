package dev.goldberry.gradle.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.gradle.api.GradleException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.goldberry.gradle.application.guest.model.GuestTarget;

@DisplayName("Goldberry's published host classifiers")
class HostTargetTest {

    @ParameterizedTest
    @CsvSource({
            "Linux, amd64, linux-x64",
            "Linux, x86_64, linux-x64",
            "Linux, aarch64, linux-aarch64",
            "Mac OS X, aarch64, macos-aarch64",
            "Darwin, arm64, macos-aarch64",
            "Windows 11, amd64, windows-x64"
    })
    void selectsPublishedClassifier(String os, String architecture, String classifier) {
        assertEquals(classifier, HostTarget.detect(os, architecture).classifier());
    }

    @ParameterizedTest
    @CsvSource({"linux-x64, linux-x64", "linux-arm64, linux-aarch64",
            "macos-arm64, macos-aarch64", "windows-x64, windows-x64"})
    void mapsGuestIdsToPublishedClassifiers(String id, String classifier) {
        var guest = GuestTarget.parse(id);
        assertEquals(classifier, guest.classifier());
        assertEquals(classifier, HostTarget.parseTargets(List.of(guest.classifier())).get(0).classifier());
    }

    @Test
    void reportsUnsupportedHostAndAvailableTargets() {
        var failure = assertThrows(GradleException.class, () -> HostTarget.detect("Mac OS X", "x86_64"));
        assertTrue(failure.getMessage().contains("Mac OS X (x86_64)"));
        assertTrue(failure.getMessage().contains("linux-x64, linux-aarch64, macos-aarch64, windows-x64"));
    }

    @Test
    void appliesTheFirstThreadFlagOnlyOnMac() {
        assertEquals(List.of("-XstartOnFirstThread"), HostTarget.MACOS_AARCH64.platformArguments());
        assertEquals(List.of(), HostTarget.WINDOWS_X64.platformArguments());
        assertEquals(List.of(), HostTarget.LINUX_X64.platformArguments());
        assertEquals(List.of(), HostTarget.LINUX_AARCH64.platformArguments());
    }

    @Test
    void parsesAListOfDestinationsInOrderWithoutDuplicates() {
        assertEquals(List.of(HostTarget.WINDOWS_X64, HostTarget.MACOS_AARCH64),
                HostTarget.parseTargets(List.of("windows-x64", " macos-aarch64 ", "windows-x64")));
    }

    @Test
    void rejectsEmptyAndUnsupportedDestinations() {
        for (var targets : List.of(List.<String>of(), List.of("linux-x64", ""), List.of("macos-x64"))) {
            var failure = assertThrows(GradleException.class, () -> HostTarget.parseTargets(targets));
            assertTrue(failure.getMessage().contains("linux-x64, linux-aarch64, macos-aarch64, windows-x64"));
        }
    }
}
