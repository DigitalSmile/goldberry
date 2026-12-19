package dev.goldberry.gradle.application.guest;

import static dev.goldberry.gradle.application.guest.model.GuestTarget.LINUX_X64;
import static dev.goldberry.gradle.application.guest.model.GuestTarget.MACOS_ARM64;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.weave.GoldberryWeaveExtension;

class GuestTargetsTest {
    @Test
    void separatesApplicationGuestsFromDistributionTargetsAndInheritsLateSettings() {
        var project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("dev.goldberry.application");
        var tasks = project.getTasks();
        assertFalse(tasks.getNames().contains("goldberryDoctor"));
        project.getPluginManager().apply("application");
        var extension = project.getExtensions().getByType(GoldberryWeaveExtension.class);
        var linux = tasks.named("goldberryDoctorLinuxX64", GuestDoctor.class).get();
        var build = tasks.named("goldberryBuildLinuxX64", LinuxGuestBuild.class).get();
        var mac = tasks.named("goldberryDoctorMacosArm64", GuestDoctor.class).get();
        extension.getTargets().set(List.of("windows-x64"));
        var targets = extension.getGuestTargets();
        assertThrows(GradleException.class, () -> targets.named("linux-x64", ignored -> {}));
        targets.linuxX64();
        targets.macosArm64();
        assertThrows(GradleException.class, targets::linuxX64);
        targets.named("macos-arm64", options -> options.execution(mode -> mode.getEmulation().set(EmulationPolicy.DENY)));
        extension.getExecution().getEmulation().set(EmulationPolicy.ALLOW);
        extension.getExecution().getBuildTask().set("packageAll");
        extension.getExecution().getWorkspaceInputs().add("common");
        targets.named("linux-x64", options -> options.execution(mode -> {
            mode.getBuildTask().set("packageLinux");
            mode.getWorkspaceInputs().add("linux");
        }));
        assertEquals("packageLinux", build.getBuildTask().get());
        assertEquals(List.of("common", "linux"), build.getWorkspaceInputs().get());
        assertEquals(linux.getPlan().get(), build.getPlan().get());
        assertEquals(EmulationPolicy.DENY, mac.getPlan().get().emulation());
        assertEquals(EmulationPolicy.ALLOW, linux.getPlan().get().emulation());
        assertEquals(List.of("windows-x64"), extension.getTargets().get());
        assertEquals(List.of(LINUX_X64, MACOS_ARM64),
                tasks.named("goldberryDoctor", GuestMatrix.class).get().getEnabledTargets().get());
    }

    @Test
    void filtersInRequestedOrderAndRefusesMalformedOrClassifierIds() {
        var all = List.of(LINUX_X64, MACOS_ARM64);
        assertEquals(List.of(MACOS_ARM64, LINUX_X64),
                GuestMatrix.select(all, "macos-arm64, linux-x64,macos-arm64"));
        for (var filter : List.of("", ",linux-x64", "linux-x64,", "macos-aarch64", "other")) {
            assertThrows(IllegalArgumentException.class, () -> GuestMatrix.select(all, filter));
        }
    }
}
