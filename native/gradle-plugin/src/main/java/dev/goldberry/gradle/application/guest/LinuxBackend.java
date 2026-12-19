package dev.goldberry.gradle.application.guest;

import java.util.Optional;

import org.gradle.api.GradleException;

import dev.goldberry.gradle.application.guest.model.EmulationPolicy;
import dev.goldberry.gradle.application.guest.model.GuestPlan;
import dev.goldberry.gradle.application.guest.model.GuestProfile;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

/// Selects a single worker command family for provisioning and execution.
enum LinuxBackend {
    X64_TCG("linux-", "TCG emulation"),
    ARM64_TCG("linux-arm64-", "TCG emulation"),
    X64_KVM("linux-kvm-", "KVM acceleration");

    final String prefix;
    final String description;

    LinuxBackend(String prefix, String description) {
        this.prefix = prefix;
        this.description = description;
    }

    static LinuxBackend select(GuestTarget target, String accelerator) {
        if (accelerator.equals("tcg")) {
            return target == GuestTarget.LINUX_ARM64 ? ARM64_TCG : X64_TCG;
        }
        if (accelerator.equals("kvm") && target == GuestTarget.LINUX_X64) {
            return X64_KVM;
        }
        throw new GradleException("Unsupported accelerator '" + accelerator + "' for " + target.id()
                + ". Choose tcg" + (target == GuestTarget.LINUX_X64 ? " or kvm." : "."));
    }

    Optional<String> blocker(String host, GuestPlan plan) {
        if (!host.equals("linux-x64") || !plan.profile().graalvmVersion().equals(GuestProfile.DEFAULT_GRAALVM)) {
            return Optional.of("Linux guest builds require a Linux x64 host and GraalVM "
                    + GuestProfile.DEFAULT_GRAALVM + ".");
        }
        if (this != X64_KVM && plan.emulation() != EmulationPolicy.ALLOW) {
            return Optional.of("The Linux x64 worker uses TCG. Set goldberry.execution.emulation to ALLOW.");
        }
        return Optional.empty();
    }

    void requireHost(String host, GuestPlan plan) {
        blocker(host, plan).ifPresent(reason -> {
            throw new GradleException(reason);
        });
    }
}
