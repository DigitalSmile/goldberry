package dev.goldberry.prototype.linux;

import java.lang.foreign.Linker;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/// Compiled only for ARM64 targets. The HotSpot builder keeps its x64 ABI.
@TargetClass(className = "jdk.internal.util.Architecture")
final class ArmArchitecture {
    @Alias private static ArmArchitecture AARCH64;

    @Substitute static ArmArchitecture current() { return AARCH64; }
    @Substitute static boolean isAARCH64() { return true; }
    @Substitute static boolean isX64() { return false; }
}

@TargetClass(className = "jdk.internal.foreign.CABI")
final class LinuxABI {
    @Alias private static LinuxABI LINUX_AARCH_64;

    @Substitute static LinuxABI current() { return LINUX_AARCH_64; }
}

@TargetClass(className = "jdk.internal.foreign.abi.aarch64.linux.LinuxAArch64Linker")
final class ArmLinker {
    @Alias static native ArmLinker getInstance();
}

@TargetClass(className = "jdk.internal.foreign.abi.SharedUtils")
final class TargetLinker {
    @Substitute static Linker getSystemLinker() {
        return (Linker) (Object) ArmLinker.getInstance();
    }
}
