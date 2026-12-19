package dev.goldberry.guest.probe.linux;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/// Exercises the publication boundary without downloading a base or running a VM.
public final class LinuxImageTest {
    private LinuxImageTest() {}

    public static void main(String[] args) throws Exception {
        var cache = Files.createTempDirectory(Path.of("."), "images-");
        var tools = Files.writeString(cache.resolve("tools"), "compiler");
        var recipe = "#!/bin/sh\ntrue\n";
        LinuxImage.Installer installer = staging -> {
            var copy = staging.resolve("tools.tar");
            if (Files.isSameFile(tools, copy) || Files.mismatch(tools, copy) != -1
                    || !Files.isRegularFile(staging.resolve("seed.iso"))) {
                throw new AssertionError("Missing installation media");
            }
            Files.writeString(staging.resolve("disk.qcow2"), "installed");
        };
        try {
            LinuxImage.X64.provision(cache, tools, recipe, staging -> {
                installer.install(staging);
                throw new IOException("guest failed");
            });
            throw new AssertionError("Published a failed installation");
        } catch (IOException failure) {
            if (!"guest failed".equals(failure.getMessage())) {
                throw failure;
            }
        }
        try (var files = Files.walk(cache)) {
            if (files.anyMatch(path -> path.endsWith("disk.qcow2") || path.endsWith("tools.tar")
                    || path.endsWith("seed.iso"))) {
                throw new AssertionError("Failed installation left its disk or media in the cache");
            }
        }

        var ready = LinuxImage.X64.provision(cache, tools, recipe, installer);
        var arm = LinuxImage.ARM64.provision(cache, tools, recipe, installer);
        var manifest = Files.readString(arm.resolve("SHA256SUMS"));
        if (ready.equals(arm) || !Files.readString(arm.resolve("recipe")).startsWith("linux-arm64-v1\n")
                || !manifest.contains("../Image") || !manifest.contains("cloudimg-arm64.img")
                || !arm.equals(LinuxImage.ARM64.provision(cache, tools, recipe, _ -> {
                    throw new AssertionError("Reinstalled a valid ARM64 image");
                }))) {
            throw new AssertionError("Cache identity must include the target, kernel and base image");
        }
        Files.writeString(cache.resolve("Image"), "damaged");
        try {
            LinuxImage.ARM64.verifiedDisk(arm);
            throw new AssertionError("Accepted unverified kernel");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("kernel")) {
                throw expected;
            }
        }
        var disk = ready.resolve("disk.qcow2");
        if (Files.exists(ready.resolve("seed.iso")) || Files.exists(ready.resolve("tools.tar"))
                || !Files.getPosixFilePermissions(disk).equals(PosixFilePermissions.fromString("r--------"))
                || !ready.equals(LinuxImage.X64.provision(cache, tools, recipe, staging -> {
                    throw new AssertionError("Reinstalled unchanged inputs");
                }))) {
            throw new AssertionError("Expected a reusable read-only disk without seed or tools");
        }
        if (ready.equals(LinuxImage.X64.provision(cache, tools, recipe + "sync\n", installer))) {
            throw new AssertionError("Reused an outdated recipe");
        }
        Files.setPosixFilePermissions(disk, PosixFilePermissions.fromString("rw-------"));
        Files.writeString(disk, "damaged");
        try {
            LinuxImage.X64.provision(cache, tools, recipe, installer);
            throw new AssertionError("Accepted damaged disk");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("Damaged Linux image")) {
                throw expected;
            }
        }
        Files.writeString(tools, "another compiler");
        if (ready.equals(LinuxImage.X64.provision(cache, tools, recipe, installer))) {
            throw new AssertionError("Reused an outdated compiler");
        }
        var base = cache.resolve("ubuntu-26.04-minimal-cloudimg-amd64.img");
        try {
            LinuxImage.X64.ensureBase(base, true);
            throw new AssertionError("Fetched Ubuntu in offline mode");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("--offline") || Files.exists(base)) {
                throw expected;
            }
        }
        Files.writeString(base, "incomplete");
        try {
            LinuxImage.X64.verifiedDisk(ready);
            throw new AssertionError("Accepted damaged Ubuntu image");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("pinned SHA-256")) {
                throw expected;
            }
        }
        System.out.println("Linux image identity, failure, publication and corruption checks passed");
    }
}
