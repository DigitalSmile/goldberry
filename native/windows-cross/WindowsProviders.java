package dev.goldberry.prototype.windows;

import java.lang.foreign.Linker;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/// The Unix builder retains its own OS and CPU. These predicates fold only in the Windows image.
@TargetClass(className = "jdk.internal.util.OperatingSystem")
final class WindowsOS {
    @Alias private static WindowsOS WINDOWS;

    @Substitute static WindowsOS current() { return WINDOWS; }
    @Substitute static boolean isWindows() { return true; }
    @Substitute static boolean isLinux() { return false; }
    @Substitute static boolean isMacOS() { return false; }
}

@TargetClass(className = "jdk.internal.util.Architecture")
final class WindowsArchitecture {
    @Alias private static WindowsArchitecture X64;

    @Substitute static WindowsArchitecture current() { return X64; }
    @Substitute static boolean isX64() { return true; }
    @Substitute static boolean isAARCH64() { return false; }
}

@TargetClass(className = "jdk.internal.foreign.CABI")
final class WindowsABI {
    @Alias private static WindowsABI WIN_64;

    @Substitute static WindowsABI current() { return WIN_64; }
}

@TargetClass(className = "jdk.internal.foreign.abi.x64.windows.Windowsx64Linker")
final class WindowsLinker {
    @Alias static native WindowsLinker getInstance();
}

@TargetClass(className = "jdk.internal.foreign.abi.SharedUtils")
final class TargetLinker {
    @Substitute static Linker getSystemLinker() {
        return (Linker) (Object) WindowsLinker.getInstance();
    }
}
