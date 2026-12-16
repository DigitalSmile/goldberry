package dev.goldberry.guest.probe;

import java.nio.file.Path;
import java.util.List;

import dev.goldberry.guest.probe.ffm.SharedEngine;

/// Entry point for the packaged feasibility probe. Only the fixed guest
/// profiles and version queries below can reach the native entry point.
final class EngineWorker {
    private EngineWorker() {}

    public static void main(String[] args) throws Throwable {
        if (args.length != 1) {
            throw new IllegalArgumentException("Select tcg or hvf.");
        }
        var command = args[0];
        if (command.equals("hvf") || command.equals("arm-hvf")) {
            requireAppleSilicon(System.getProperty("os.name"), System.getProperty("os.arch"));
        }
        if (command.equals("tcg") || command.equals("hvf")) {
            // Launch the signed executable again. A developer JDK would not
            // exercise either the packaged runtime or the Mac entitlement.
            var launcher = System.getProperty("jpackage.app-path");
            if (launcher == null || !Path.of(launcher).isAbsolute()) {
                throw new IllegalStateException("Use the packaged probe launcher.");
            }
            var checks = new EngineChecks(List.of(launcher));
            checks.versions();
            if (command.equals("tcg")) {
                checks.boot("pc-tcg");
                checks.boot("arm-tcg");
            } else {
                checks.boot("arm-hvf");
            }
            return;
        }
        var home = Path.of(System.getProperty("goldberry.engine.home"));
        System.exit(SharedEngine.run(home, arguments(command, home)));
    }

    static void requireAppleSilicon(String os, String arch) {
        if (!os.startsWith("Mac") || !arch.equals("aarch64")) {
            throw new IllegalStateException("HVF requires a native Apple Silicon launcher on macOS.");
        }
    }

    static String[] arguments(String command, Path home) {
        return switch (command) {
            case "qemu-img", "qemu-system-x86_64", "qemu-system-aarch64" -> new String[]{command, "--version"};
            case "pc-tcg" -> new String[]{"qemu-system-x86_64", "-L", home.toString(), "-machine", "pc,accel=tcg",
                    "-nodefaults", "-display", "none", "-serial", "stdio", "-boot", "a", "-drive",
                    "file=" + home.resolve("boot.img").toString().replace(",", ",,") + ",format=raw,if=floppy,readonly=on"};
            case "arm-tcg", "arm-hvf" -> {
                var hvf = command.equals("arm-hvf");
                // Use the user-space interrupt controller even on macOS 14.
                // A missing HVF device or entitlement must stop this boot.
                yield new String[]{"qemu-system-aarch64", "-machine", "virt", "-accel",
                        hvf ? "hvf,kernel-irqchip=off" : "tcg", "-cpu", hvf ? "host" : "cortex-a57",
                        "-nodefaults", "-display", "none", "-serial", "stdio", "-kernel",
                        home.resolve("virt.bin").toString()};
            }
            default -> throw new IllegalArgumentException("Unknown engine probe command.");
        };
    }
}
