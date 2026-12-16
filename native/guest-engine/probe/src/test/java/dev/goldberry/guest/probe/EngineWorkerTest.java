package dev.goldberry.guest.probe;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.goldberry.guest.probe.ffm.SharedEngine;

/// Exercises development launches and the C fixture without including them in the app image.
final class EngineWorkerTest {
    private EngineWorkerTest() {}

    public static void main(String[] args) throws Throwable {
        if (args.length > 0 && args[0].equals("fixture")) {
            if (System.getenv("_JPACKAGE_LAUNCHER") != null) {
                throw new AssertionError("A new child must read its own launcher configuration");
            }
            System.exit(SharedEngine.run(Path.of("."), args));
        }
        var fixture = checks(EngineWorkerTest.class);
        try (var returning = fixture.start("fixture", "two words", "", "λ");
                var exiting = fixture.start("fixture", "two words", "", "exit")) {
            returning.expectExit(23);
            exiting.expectExit(24);
        }
        profiles();
        System.out.println("C argv, return, exit and profile checks passed");
        if (args.length != 0) {
            var checks = checks(EngineWorker.class);
            checks.versions();
            checks.boot("pc-tcg");
            if (args[0].equals("both")) {
                checks.boot("arm-tcg");
            }
        }
    }

    private static EngineChecks checks(Class<?> entry) {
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
}
