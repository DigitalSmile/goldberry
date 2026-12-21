package dev.goldberry.gradle.application.cross;

import java.io.IOException;

/// Pinned CE 25i6 inputs and platform names used by each GNU/Linux cross compiler.
enum LinuxTarget {
    ARM64("linux-aarch64", "aarch64", "aarch64-linux-gnu", "LinuxProviders.java",
            "/lib/ld-linux-aarch64.so.1", "AArch64LibCHelperDirectives",
            "d8e6edf0009bb5d70c6a670eb030d36aa804795427306434c0f7f63c01435307"),
    X64("linux-x64", "amd64", "x86_64-linux-gnu", "LinuxX64Providers.java",
            "/lib64/ld-linux-x86-64.so.2", "AMD64LibCHelperDirectives",
            "d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0");

    final String id;
    final String arch;
    final String triple;
    final String driver;
    final String providers;
    final String loader;
    final String directive;
    final String archive;

    LinuxTarget(String id, String arch, String triple, String providers, String loader, String directive, String archive) {
        this.id = id;
        this.arch = arch;
        this.triple = triple;
        this.driver = triple + "-gcc";
        this.providers = providers;
        this.loader = loader;
        this.directive = directive;
        this.archive = archive;
    }

    static LinuxTarget of(String id) throws IOException {
        for (var target : values()) {
            if (target.id.equals(id)) return target;
        }
        throw new IOException("Unsupported Linux cross target " + id);
    }

    String host() {
        return this == ARM64 ? X64.id : ARM64.id;
    }

    String sysrootProperty() {
        return this == ARM64 ? "goldberry.linuxArm64Sysroot" : "goldberry.linuxX64Sysroot";
    }
}
