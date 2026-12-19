package dev.goldberry.guest.probe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;

import dev.goldberry.guest.probe.ambrosia.Ambrosia;
import dev.goldberry.guest.probe.ffm.SharedEngine;
import dev.goldberry.guest.probe.ffm.SharedEngine.Capability;

/// Exercises development launches and the C fixture without including them in the app image.
final class EngineWorkerTest {
    private EngineWorkerTest() {}

    public static void main(String[] args) throws Throwable {
        if (args.length > 0 && args[0].equals("abi")) {
            verifyAdapter();
            return;
        }
        if (args.length > 0 && args[0].equals("fixture")) {
            if (System.getenv("_JPACKAGE_LAUNCHER") != null) {
                throw new AssertionError("A new child must read its own launcher configuration");
            }
            System.exit(SharedEngine.run(Path.of("."), args));
        }
        var fixture = checks(EngineWorkerTest.class);
        try (var good = fixture.start("abi")) {
            good.expectExit(0);
        }
        var incompatible = fixture.builder("abi");
        incompatible.environment().put("GB_FIXTURE_ABI", "2");
        try (var mismatch = new EngineChecks.Worker(incompatible.inheritIO().start(), "incompatible adapter")) {
            mismatch.expectExit(0);
        }
        try (var returning = fixture.start("fixture", "two words", "", "λ");
                var exiting = fixture.start("fixture", "two words", "", "exit")) {
            returning.expectExit(23);
            exiting.expectExit(24);
        }
        profiles();
        ambrosia();
        WorkerSessionTest.check();
        WorkspaceTest.run();
        BuildSessionTest.check();
        LinuxSupervisorTest.check();
        System.out.println("C argv, return, exit and profile checks passed");
        if (args.length != 0) {
            var checks = checks(EngineWorker.class);
            checks.versions();
            checks.boot("pc-tcg");
            WorkerSessionTest.real("pc-tcg");
            if (args[0].equals("both")) {
                checks.boot("arm-tcg");
                WorkerSessionTest.real("arm-tcg");
            }
        }
    }

    private static void verifyAdapter() throws Throwable {
        var home = Path.of(".");
        if (System.getenv("GB_FIXTURE_ABI") != null) {
            try {
                SharedEngine.capabilities(home, "fixture");
                throw new AssertionError("Accepted ABI mismatch");
            } catch (IllegalStateException expected) {
                if (!expected.getMessage().contains("ABI")) {
                    throw expected;
                }
            }
            return;
        }
        var features = Set.of(Capability.X86_64, Capability.TCG);
        if (!features.equals(SharedEngine.capabilities(home, "fixture"))) {
            throw new AssertionError("Unexpected capability mask");
        }
        try {
            SharedEngine.run(home, Set.of(Capability.HVF), "fixture");
            throw new AssertionError("Accepted missing HVF");
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("HVF")) {
                throw expected;
            }
        }
        for (var invalid : List.of("embedded\0nul", "\udc00", "λ".repeat(32768))) {
            try {
                SharedEngine.run(home, "fixture", invalid);
                throw new AssertionError("Accepted invalid argument");
            } catch (IllegalArgumentException expected) {
                // Invalid strings must be rejected before native entry.
            }
        }
        if (SharedEngine.run(home, features, "fixture", "two words", "", "λ") != 23) {
            throw new AssertionError("Failed to run after feature negotiation");
        }
        try {
            SharedEngine.run(home, "fixture");
            throw new AssertionError("Entered engine twice");
        } catch (IllegalStateException expected) {
            // A native return still consumes this process.
        }
    }

    static EngineChecks checks(Class<?> entry) {
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        if (System.getProperty("os.name").startsWith("Mac")) {
            command.add("-XstartOnFirstThread");
        }
        command.addAll(List.of("--enable-native-access=ALL-UNNAMED", "-Dgoldberry.engine.home=.",
                "-cp", System.getProperty("java.class.path"), entry.getName()));
        return new EngineChecks(command);
    }

    private static void profiles() {
        var home = Path.of("engine, folder");
        var hvf = List.of(EngineWorker.arguments("arm-hvf", home));
        if (!hvf.equals(List.of("qemu-system-aarch64", "-machine", "virt", "-accel", "hvf,kernel-irqchip=off",
                "-cpu", "host", "-nodefaults", "-display", "none", "-serial", "stdio",
                "-kernel", home.resolve("virt.bin").toString()))) {
            throw new AssertionError("HVF must be the only accelerator: " + hvf);
        }
        var drive = EngineWorker.arguments("pc-tcg", home);
        if (!drive[drive.length - 1].equals("file=engine,, folder/boot.img,format=raw,if=floppy,readonly=on")) {
            throw new AssertionError("Unsafe QEMU drive path");
        }
        EngineWorker.requireAppleSilicon("Mac OS X", "aarch64");
        for (var os : List.of("Linux", "Mac OS X")) {
            try {
                EngineWorker.requireAppleSilicon(os, os.equals("Linux") ? "aarch64" : "x86_64");
                throw new AssertionError("Expected unsupported HVF host");
            } catch (IllegalStateException expected) {
                // Unsupported hosts must not be silently emulated.
            }
        }
        try {
            EngineWorker.arguments("../unbundled", home);
            throw new AssertionError("Accepted an arbitrary library");
        } catch (IllegalArgumentException expected) {
            // Only fixed entry points are allowed.
        }
    }

    private static void ambrosia() throws IOException {
        var blank = new Ambrosia(false, OptionalLong.empty());
        var restored = new Ambrosia(true, OptionalLong.of(Long.parseUnsignedLong("18446744073709551615")));
        var console = List.of("-smp", "4", "-m", "8G", "-nodefaults", "-display", "none", "-no-reboot",
                "-bios", "ambrosia.bin", "-chardev", "stdio,id=console,mux=on", "-serial", "chardev:console");
        var tcg = new ArrayList<>(List.of("qemu-system-aarch64", "-machine", "vmapple,uuid=0x47424d41",
                "-accel", "tcg,thread=multi"));
        tcg.addAll(console);
        tcg.addAll(List.of(
                "-drive", "if=pflash,format=raw,file.driver=null-co,file.read-zeroes=on,file.size=64M",
                "-drive", "if=none,id=aux,format=raw,file.driver=null-co,file.read-zeroes=on,file.size=64M",
                "-device", "vmapple-virtio-blk-pci,variant=aux,drive=aux",
                "-drive", "if=pflash,format=raw,file.driver=null-co,file.read-zeroes=on,file.size=64G",
                "-drive", "if=none,id=root,format=raw,file.driver=null-co,file.read-zeroes=on,file.size=64G",
                "-device", "vmapple-virtio-blk-pci,variant=root,drive=root"));
        var hvf = new ArrayList<>(List.of("qemu-system-aarch64", "-machine", "vmapple,uuid=0xffffffffffffffff",
                "-accel", "hvf,kernel-irqchip=on"));
        hvf.addAll(console);
        hvf.addAll(List.of("-device", "loader,file=config.cpio,addr=0x120000000,force-raw=on",
                "-drive", "if=pflash,format=raw,file=aux.img.trimmed",
                "-drive", "if=none,id=aux,format=raw,file=aux.img.trimmed",
                "-device", "vmapple-virtio-blk-pci,variant=aux,drive=aux",
                "-drive", "if=pflash,format=raw,file=disk.img",
                "-drive", "if=none,id=root,format=raw,file=disk.img",
                "-device", "vmapple-virtio-blk-pci,variant=root,drive=root"));
        if (!blank.command().equals("vmapple-tcg") || !List.of(blank.arguments()).equals(tcg)
                || !restored.command().equals("vmapple-hvf") || !List.of(restored.arguments()).equals(hvf)) {
            throw new AssertionError("Expected isolated VMApple profiles with persistent restore disks");
        }
        var emulated = new Ambrosia(false, restored.restoredId());
        for (var profile : List.of(emulated, restored)) {
            var setup = List.of(profile.setupArguments());
            if (!setup.containsAll(List.of("-qmp", "stdio", "-serial", "file:serial.log", "-nic", "none"))
                    || setup.contains("-trace") || setup.contains("-chardev")
                    || !setup.contains("if=none,id=root,format=raw,file=disk.img")) {
                throw new AssertionError("Second boot must isolate QMP from the guest serial port");
            }
        }
        try {
            blank.setupArguments();
            throw new AssertionError("Blank media accepted for second boot");
        } catch (IllegalArgumentException expected) {
            // No machine identity.
        }
        var emulatedArgs = new ArrayList<>(hvf);
        emulatedArgs.set(emulatedArgs.indexOf("hvf,kernel-irqchip=on"), "tcg,thread=multi");
        emulatedArgs.addAll(emulatedArgs.indexOf("-drive"), List.of("-trace", "enable=arm_psci_call"));
        if (!emulated.command().equals("vmapple-tcg") || !List.of(emulated.arguments()).equals(emulatedArgs)) {
            throw new AssertionError("Software first boot must use the same identity, configuration and drives");
        }
        rejectZeroId(true);
        rejectZeroId(false);
        var reset = "arm_psci_call PSCI Call x0=0x0000000084000009 x1=0x0000000000000000";
        var calls = new BufferedReader(new StringReader(reset + "\n" + reset.replace("09 ", "08 ")));
        Ambrosia.checkReset(calls);
        if (calls.readLine() != null) {
            throw new AssertionError("Power-management trace was not fully drained");
        }
        for (var log : List.of("", reset.replace("09 ", "08 "), reset.replace("09 ", "090 "))) {
            try {
                Ambrosia.checkReset(new BufferedReader(new StringReader(log)));
                throw new AssertionError("Missing reset must fail first boot");
            } catch (IOException expected) {
                // Exiting successfully is also possible on a power-off request.
            }
        }

        var banner = "ambrosia: Ambrosia 0.1.3\nambrosia: 4 CPUs, RAM 0x100000000-0x300000000, ECID ";
        var empty = banner + "0x47424d41\n";
        var machine = banner + "0xffffffffffffffff\n";
        var gpt = "ambrosia: can't read the boot objects: GPT: no header signature at LBA 1\n";
        var config = "ambrosia: configuration: 1024 bytes, 0 kexts, 6 patches, graphics driver none\n";
        var volume = "ambrosia: macOS 12345678-1234-1234-1234-123456789abc, boot objects " + "A".repeat(96) + "\n";
        var kernel = "ambrosia: kernel collection: 216 entries, 0x4dac000 bytes at 0x100a70000\n";
        var jump = "ambrosia: entering the kernel at 0x103920480\n";
        var boot = config + volume + kernel + jump;
        blank.checkSerial(new BufferedReader(new StringReader(empty + gpt)));
        restored.checkSerial(new BufferedReader(new StringReader(machine + boot)));
        emulated.checkSerial(new BufferedReader(new StringReader(machine + boot)));
        for (var log : List.of(empty, empty + boot, machine + gpt, empty + gpt.replace("LBA 1", "LBA 2"))) {
            rejectSerial(blank, log);
        }
        for (var log : List.of(empty + boot, machine + gpt, machine + volume + kernel + jump,
                machine + config + volume + jump, machine + config + volume + kernel,
                machine + kernel + config + jump, machine + config + gpt + kernel + jump,
                machine + boot.replace("0x103920480", "invalid"), machine.replace("0.1.3", "0.1.2") + boot)) {
            rejectSerial(restored, log);
            rejectSerial(emulated, log);
        }
    }

    private static void rejectZeroId(boolean hvf) {
        try {
            new Ambrosia(hvf, OptionalLong.of(0));
            throw new AssertionError("A restore needs a nonzero ECID");
        } catch (IllegalArgumentException expected) {
            // Both profiles use the ID from the personalized disks.
        }
    }

    private static void rejectSerial(Ambrosia profile, String log) {
        try {
            profile.checkSerial(new BufferedReader(new StringReader(log)));
            throw new AssertionError("Accepted unexpected " + profile.command() + " serial output: " + log);
        } catch (IOException expected) {
            // A partial boot or a different machine cannot qualify this profile.
        }
    }
}
