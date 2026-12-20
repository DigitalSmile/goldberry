package dev.goldberry.prototype.linux;

import java.lang.foreign.Linker;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/// Compiled only for x64 targets. The HotSpot builder keeps its ARM64 ABI.
@TargetClass(className = "jdk.internal.util.Architecture")
final class X64Architecture {
    @Alias private static X64Architecture X64;

    @Substitute static X64Architecture current() { return X64; }
    @Substitute static boolean isAARCH64() { return false; }
    @Substitute static boolean isX64() { return true; }
}

@TargetClass(className = "jdk.internal.foreign.CABI")
final class SysVABI {
    @Alias private static SysVABI SYS_V;

    @Substitute static SysVABI current() { return SYS_V; }
}

@TargetClass(className = "jdk.internal.foreign.abi.x64.sysv.SysVx64Linker")
final class X64Linker {
    @Alias static native X64Linker getInstance();
}

@TargetClass(className = "jdk.internal.foreign.abi.SharedUtils")
final class X64TargetLinker {
    @Substitute static Linker getSystemLinker() {
        return (Linker) (Object) X64Linker.getInstance();
    }
}
