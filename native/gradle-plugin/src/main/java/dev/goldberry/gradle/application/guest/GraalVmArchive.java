package dev.goldberry.gradle.application.guest;

import java.util.Optional;

import dev.goldberry.gradle.application.guest.model.GuestProfile;

/// GraalVM Community release inputs for the initial toolchain rehearsal.
/// Declaring a digest does not verify a download or qualify the target OS.
record GraalVmArchive(String fileName, String sha256) {
    // https://github.com/graalvm/graalvm-ce-builds/releases/tag/graal-25.4.4.1.1
    static Optional<GraalVmArchive> candidate(GuestProfile profile) {
        if (!profile.graalvmVersion().equals("25.4.4.1.1")) {
            return Optional.empty();
        }
        return Optional.of(switch (profile.target()) {
            case LINUX_X64 -> new GraalVmArchive("graalvm-community-jdk-25i4-25.0.4.1.1_linux-x64_bin.tar.gz",
                    "05ccbbe783210b6886ff7b08fcd0b061c5dce4852b05db87284fc0e24abb08e2");
            case LINUX_ARM64 -> new GraalVmArchive("graalvm-community-jdk-25i4-25.0.4.1.1_linux-aarch64_bin.tar.gz",
                    "e5f5e2f59643cf96765c741dc00b206f86c69c8c1bf843fe26050c871e0e2dbc");
            case WINDOWS_X64 -> new GraalVmArchive("graalvm-community-jdk-25i4-25.0.4.1.1_windows-x64_bin.zip",
                    "2733ea1331f1a98b05dd55a768b07347051dad48f030dbbfa191b11a2ccf4144");
            case MACOS_ARM64 -> new GraalVmArchive("graalvm-community-jdk-25i4-25.0.4.1.1_macos-aarch64_bin.tar.gz",
                    "4ec9932aa4aab1afca0ea31982d32d6f956615c61fe21a227b49756b25adda4f");
        });
    }
}
