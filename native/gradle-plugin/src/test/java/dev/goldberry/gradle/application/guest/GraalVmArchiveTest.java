package dev.goldberry.gradle.application.guest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;

import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

class GraalVmArchiveTest {
    @Test
    void selectsDistinctPlatformArchivesOnlyForThePinnedRelease() {
        var digests = new HashSet<String>();
        for (var target : GuestTarget.values()) {
            var profile = new GuestProfile(target, GuestProfile.DEFAULT_GRAALVM);
            var archive = GraalVmArchive.candidate(profile).orElseThrow();
            var suffix = target == GuestTarget.WINDOWS_X64 ? ".zip" : ".tar.gz";
            assertEquals("graalvm-community-jdk-25i4-25.0.4.1.1_" + target.classifier() + "_bin" + suffix,
                    archive.fileName());
            assertTrue(archive.sha256().matches("[a-f0-9]{64}"));
            assertTrue(digests.add(archive.sha256()));
            assertTrue(GraalVmArchive.candidate(new GuestProfile(target, "25.4.4.1.2")).isEmpty());
        }
    }
}
