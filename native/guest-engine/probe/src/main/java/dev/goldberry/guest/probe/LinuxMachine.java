package dev.goldberry.guest.probe;

import java.util.Set;

import dev.goldberry.guest.probe.ffm.SharedEngine.Capability;
import dev.goldberry.guest.probe.linux.LinuxImage;

/// Fixed launch profiles. The x64 machines share a disk format but never fall back to one another.
enum LinuxMachine {
    X64("linux-", LinuxImage.X64, "tcg,thread=multi", "max", Capability.X86_64, Capability.TCG),
    ARM64("linux-arm64-", LinuxImage.ARM64, "tcg,thread=multi", "cortex-a72", Capability.AARCH64, Capability.TCG),
    // The adapter has no KVM capability bit. QEMU checks KVM at launch.
    KVM("linux-kvm-", LinuxImage.X64, "kvm", "host", Capability.X86_64);

    private final String prefix;
    final LinuxImage image;
    final String accelerator;
    final String cpu;
    final Set<Capability> required;

    LinuxMachine(String prefix, LinuxImage image, String accelerator, String cpu, Capability... required) {
        this.prefix = prefix;
        this.image = image;
        this.accelerator = accelerator;
        this.cpu = cpu;
        this.required = Set.of(required);
    }

    static LinuxMachine forCommand(String command) {
        if (command.startsWith(KVM.prefix)) {
            return KVM;
        }
        return command.startsWith(ARM64.prefix) ? ARM64 : X64;
    }

    String command(String operation) {
        return prefix + operation;
    }
}
