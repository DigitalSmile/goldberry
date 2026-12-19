package dev.goldberry.guest.probe;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.goldberry.guest.probe.ambrosia.Ambrosia;
import dev.goldberry.guest.probe.ffm.SharedEngine;
import dev.goldberry.guest.probe.ffm.SharedEngine.Capability;
import dev.goldberry.guest.probe.protocol.LinuxJob;

/// Entry point for the packaged feasibility probe. Only the fixed guest
/// profiles and version queries below can reach the native entry point.
final class EngineWorker {
    private EngineWorker() {}

    public static void main(String[] args) throws Throwable {
        if (args.length == 0) {
            throw new IllegalArgumentException("Select tcg or hvf.");
        }
        var command = args[0];
        var machine = LinuxMachine.forCommand(command);
        var image = machine.image;
        if (command.equals(machine.command("prepare")) && args.length == 3) {
            var checks = packagedChecks();
            System.out.println(image.prepare(Path.of(args[1]), Path.of(args[2]), dir -> checks.installLinux(dir, machine)));
            return;
        }
        if (command.equals(machine.command("disk")) && args.length == 1) {
            watchParent();
            var home = Path.of(System.getProperty("goldberry.engine.home"));
            System.exit(SharedEngine.run(home, Set.of(Capability.IMAGE), image.createDisk()));
            return;
        }
        if (command.equals(machine.command("cloud-build"))) {
            if (args.length != 4) {
                throw new IllegalArgumentException("Expected " + command + " <image-dir> <absolute-task-path> <job-uuid>.");
            }
            var job = LinuxJob.project(args[2], args[3], image.target());
            packagedChecks().linuxJob(job, machine, List.of(args[1]));
            return;
        }
        if (command.equals("linux-job") || command.equals("linux-cloud-job")) {
            int count = command.equals("linux-job") ? 1 : 2;
            if (args.length != count && !(args.length == count + 1 && args[count].equals("--native"))) {
                throw new IllegalArgumentException("Expected linux-job or linux-cloud-job <image-dir>, then optional --native.");
            }
            var job = args.length == count ? LinuxJob.JVM : LinuxJob.NATIVE;
            packagedChecks().linuxJob(job, machine, count == 2 ? List.of(args[1]) : List.of());
            return;
        }
        if (command.equals(machine.command("install")) && args.length == 1
                || command.equals(machine.command("engine")) && (args.length == 3 || args.length == 4)) {
            watchParent();
            var home = Path.of(System.getProperty("goldberry.engine.home"));
            var argv = args.length == 1 ? installArguments(home, machine)
                    : linuxArguments(home, UUID.fromString(args[1]), args[2], machine,
                            args.length == 4 ? image.verifiedDisk(Path.of(args[3])) : null);
            Files.createFile(Path.of("console.log"));
            System.err.println("Starting " + image.target() + " with -accel " + machine.accelerator + " -cpu " + machine.cpu);
            System.exit(SharedEngine.run(home, machine.required, argv));
            return;
        }
        if (command.equals("session") && args.length == 3) {
            required(args[2]);
            if (!packagedChecks().session(args[1], args[2])) {
                System.exit(1);
            }
            return;
        }
        if (command.equals("engine") && args.length == 2) {
            controlled(args[1]);
            return;
        }
        if (command.equals("hvf") || command.equals("arm-hvf") || command.equals("vmapple-hvf")) {
            requireAppleSilicon(System.getProperty("os.name"), System.getProperty("os.arch"));
        }
        if (args.length > 1) {
            ambrosia(args);
            return;
        }
        if (command.equals("tcg") || command.equals("hvf")) {
            var checks = packagedChecks();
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
        var features = switch (command) {
            case "qemu-img" -> Set.of(Capability.IMAGE);
            case "qemu-system-x86_64" -> Set.of(Capability.X86_64);
            case "qemu-system-aarch64" -> Set.of(Capability.AARCH64);
            default -> required(command);
        };
        System.exit(SharedEngine.run(home, features, arguments(command, home)));
    }

    private static Set<Capability> required(String profile) {
        return switch (profile) {
            case "pc-tcg" -> Set.of(Capability.X86_64, Capability.TCG);
            case "arm-tcg" -> Set.of(Capability.AARCH64, Capability.TCG);
            case "arm-hvf" -> Set.of(Capability.AARCH64, Capability.HVF);
            default -> throw new IllegalArgumentException("Expected pc-tcg, arm-tcg or arm-hvf.");
        };
    }

    private static void controlled(String profile) throws Throwable {
        var required = required(profile);
        if (required.contains(Capability.HVF) && !isAppleSilicon(System.getProperty("os.name"), System.getProperty("os.arch"))) {
            System.out.println("ACCELERATOR_UNAVAILABLE");
            return;
        }
        watchParent();
        var home = Path.of(System.getProperty("goldberry.engine.home"));
        var argv = arguments(profile, home);
        var features = SharedEngine.capabilities(home, argv[0]);
        if (!features.containsAll(required)) {
            throw new IllegalStateException("Missing native capabilities for " + profile);
        }
        // The supervisor owns the control channel. After the start byte, the
        // native serial device has exclusive use of both standard streams.
        System.out.println(SharedEngine.ABI_VERSION + " "
                + features.stream().sorted().map(Enum::name).collect(Collectors.joining(",")));
        System.out.flush();
        int request = System.in.read();
        if (request == 'Q') {
            return;
        }
        if (request != 'S') {
            throw new IllegalArgumentException("Expected a worker start request.");
        }
        System.exit(SharedEngine.run(home, required, argv));
    }

    private static void watchParent() {
        // A supervisor crash must not strand the guest waiting for input.
        var parent = ProcessHandle.current().parent().orElseThrow();
        parent.onExit().thenRun(() -> Runtime.getRuntime().halt(1));
    }

    private static List<String> linux(Path home, String memory, String port, LinuxMachine machine) {
        var arm = machine == LinuxMachine.ARM64;
        return new ArrayList<>(List.of(arm ? "qemu-system-aarch64" : "qemu-system-x86_64",
                "-L", home.toString(), "-L", ".", "-machine", arm ? "virt,gic-version=3" : "pc",
                "-accel", machine.accelerator, "-cpu", machine.cpu, "-smp", "2",
                "-m", memory, "-no-reboot",
                "-nodefaults", "-display", "none", "-nic", "none", "-serial", "file:console.log",
                "-chardev", "stdio,id=agent,signal=off", "-device", "virtio-serial-pci",
                "-device", "virtserialport,chardev=agent,name=dev.goldberry." + port));
    }

    // TCG can take longer than systemd's default 90 seconds to enumerate the disks.
    private static void armKernel(List<String> argv, Path cache, String extra) {
        argv.addAll(List.of("-kernel", cache.resolve("Image").toString(), "-append",
                "root=/dev/vda1 rootwait ro console=ttyAMA0 modules_load=rtc-pl031 systemd.default_device_timeout_sec=600s "
                        + "systemd.default_timeout_start_sec=600s systemd.mask=systemd-networkd-wait-online.service " + extra));
    }

    static String[] installArguments(Path home, LinuxMachine machine) {
        var argv = linux(home, "4096", "provision", machine);
        if (machine == LinuxMachine.ARM64) {
            armKernel(argv, Path.of(".."), "ds=nocloud");
        } else {
            argv.addAll(List.of("-smbios", "type=1,serial=ds=nocloud"));
        }
        argv.addAll(List.of("-drive", "file=disk.qcow2,format=qcow2,if=virtio",
                "-drive", "file=tools.tar,format=raw,if=virtio,readonly=on",
                "-drive", machine == LinuxMachine.ARM64 ? "file=seed.iso,format=raw,if=virtio,readonly=on"
                        : "file=seed.iso,format=raw,media=cdrom,readonly=on"));
        return argv.toArray(String[]::new);
    }

    static String[] linuxArguments(Path home, UUID boot, String profile, LinuxMachine machine, Path disk) {
        var memory = switch (profile) {
            case "JVM" -> "4096";
            case "NATIVE" -> "8192";
            default -> throw new IllegalArgumentException("Unknown Linux profile.");
        };
        var argv = linux(home, memory, "agent", machine);
        if (disk == null) {
            var arm = machine == LinuxMachine.ARM64;
            argv.addAll(List.of("-kernel", arm ? "Image" : "vmlinuz", "-initrd", "initramfs",
                    "-append", "rootfstype=ramfs console=" + (arm ? "ttyAMA0" : "ttyS0")
                            + " quiet panic=-1 goldberry.boot=" + boot));
        } else {
            if (machine == LinuxMachine.ARM64) {
                armKernel(argv, disk.getParent().getParent(), "goldberry.boot=" + boot);
            }
            argv.addAll(List.of("-uuid", boot.toString(), "-drive",
                    "file=" + disk.toString().replace(",", ",,") + ",format=qcow2,if=virtio,snapshot=on"));
        }
        return argv.toArray(String[]::new);
    }

    private static void ambrosia(String[] args) throws Throwable {
        boolean setup = args[1].equals("setup") && args.length == 3 && args[0].startsWith("vmapple-");
        if (!setup && (!args[1].equals("ambrosia") || args.length > 3)) {
            throw new IllegalArgumentException("Expected ambrosia and an optional restored machine ID.");
        }
        var hvf = switch (args[0]) {
            case "tcg", "vmapple-tcg" -> false;
            case "hvf", "vmapple-hvf" -> true;
            default -> throw new IllegalArgumentException("Unknown VMApple mode.");
        };
        var profile = new Ambrosia(hvf, args.length == 3
                ? OptionalLong.of(Long.parseUnsignedLong(args[2])) : OptionalLong.empty());
        if (args[0].startsWith("vmapple-")) {
            var features = Set.of(Capability.AARCH64, Capability.VMAPPLE, hvf ? Capability.HVF : Capability.TCG);
            var argv = setup ? profile.setupArguments() : profile.arguments();
            System.exit(SharedEngine.run(Path.of(System.getProperty("goldberry.engine.home")), features, argv));
            return;
        }
        packagedChecks().ambrosia(profile);
    }

    private static EngineChecks packagedChecks() {
        // Launch the signed executable again so each child gets the same runtime and entitlements.
        var launcher = System.getProperty("jpackage.app-path");
        if (launcher == null || !Path.of(launcher).isAbsolute()) {
            throw new IllegalStateException("Use the packaged probe launcher.");
        }
        return new EngineChecks(List.of(launcher));
    }

    static void requireAppleSilicon(String os, String arch) {
        if (!isAppleSilicon(os, arch)) {
            throw new IllegalStateException("HVF requires a native Apple Silicon launcher on macOS.");
        }
    }

    private static boolean isAppleSilicon(String os, String arch) {
        return os.startsWith("Mac") && arch.equals("aarch64");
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
