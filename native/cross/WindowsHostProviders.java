package dev.goldberry.prototype.unix;

import java.lang.foreign.Linker;
import java.nio.channels.spi.SelectorProvider;
import java.util.function.Function;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import org.graalvm.nativeimage.Platform;

/// The private JVM retains the Windows providers. Native Image folds the target
/// tests and initializes this holder when the Unix application starts.
final class WindowsHostProviders {
    static final SelectorImpl SELECTOR = (SelectorImpl) (Object) new UnixSelector();

    /// Only one of the Unix selector implementations is present in each patched JDK.
    public static final class SelectorName implements Function<TargetClass, String> {
        @Override
        public String apply(TargetClass annotation) {
            return Platform.includedIn(Platform.LINUX.class) ? "sun.nio.ch.EPollSelectorProvider"
                    : "sun.nio.ch.KQueueSelectorProvider";
        }
    }

    /// The native linker singleton's return type is the platform-specific class itself.
    public static final class LinkerName implements Function<TargetClass, String> {
        @Override
        public String apply(TargetClass annotation) {
            if (Platform.includedIn(Platform.MACOS.class)) {
                return "jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker";
            }
            return Platform.includedIn(Platform.AARCH64.class)
                    ? "jdk.internal.foreign.abi.aarch64.linux.LinuxAArch64Linker"
                    : "jdk.internal.foreign.abi.x64.sysv.SysVx64Linker";
        }
    }
}

@TargetClass(className = "jdk.internal.util.OperatingSystem")
final class UnixOS {
    @Alias private static UnixOS LINUX;
    @Alias private static UnixOS MACOS;

    @Substitute static UnixOS current() { return isLinux() ? LINUX : MACOS; }
    @Substitute static boolean isWindows() { return false; }
    @Substitute static boolean isLinux() { return Platform.includedIn(Platform.LINUX.class); }
    @Substitute static boolean isMacOS() { return Platform.includedIn(Platform.MACOS.class); }
}

@TargetClass(className = "jdk.internal.util.Architecture")
final class UnixArchitecture {
    @Alias private static UnixArchitecture X64;
    @Alias private static UnixArchitecture AARCH64;

    @Substitute static UnixArchitecture current() { return isX64() ? X64 : AARCH64; }
    @Substitute static boolean isX64() { return Platform.includedIn(Platform.AMD64.class); }
    @Substitute static boolean isAARCH64() { return Platform.includedIn(Platform.AARCH64.class); }
}

@TargetClass(className = "jdk.internal.foreign.CABI")
final class UnixABI {
    @Alias private static UnixABI SYS_V;
    @Alias private static UnixABI LINUX_AARCH_64;
    @Alias private static UnixABI MAC_OS_AARCH_64;

    @Substitute static UnixABI current() {
        if (Platform.includedIn(Platform.MACOS.class)) return MAC_OS_AARCH_64;
        return Platform.includedIn(Platform.AARCH64.class) ? LINUX_AARCH_64 : SYS_V;
    }
}

@TargetClass(classNameProvider = WindowsHostProviders.LinkerName.class)
final class UnixLinker {
    @Alias static native UnixLinker getInstance();
}

@TargetClass(className = "jdk.internal.foreign.abi.SharedUtils")
final class TargetLinker {
    @Substitute static Linker getSystemLinker() { return (Linker) (Object) UnixLinker.getInstance(); }
}

@TargetClass(className = "sun.nio.ch.SelectorProviderImpl")
final class SelectorImpl {}

@TargetClass(classNameProvider = WindowsHostProviders.SelectorName.class)
final class UnixSelector {
    @Alias UnixSelector() {}
}

@TargetClass(className = "sun.nio.ch.DefaultSelectorProvider")
final class TargetSelector {
    @Substitute static SelectorImpl get() { return WindowsHostProviders.SELECTOR; }
}

@TargetClass(SelectorProvider.class)
final class TargetSelectorLookup {
    @Substitute static SelectorProvider provider() { return (SelectorProvider) (Object) WindowsHostProviders.SELECTOR; }
}
