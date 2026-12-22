package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.foreign.Linker;
import java.nio.channels.spi.AsynchronousChannelProvider;
import java.nio.channels.spi.SelectorProvider;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeSystemProperties;

/// The JDK folds these predicates when building java.base. Override only
/// the image's view so the compiler can still use Linux on x64 or ARM64.
@TargetClass(className = "jdk.internal.util.OperatingSystem")
final class DarwinOS {
    @Alias private static DarwinOS MACOS;

    @Substitute static DarwinOS current() { return MACOS; }
    @Substitute static boolean isMacOS() { return true; }
    @Substitute static boolean isLinux() { return false; }
}

@TargetClass(className = "jdk.internal.util.Architecture")
final class DarwinArchitecture {
    @Alias private static DarwinArchitecture AARCH64;

    @Substitute static DarwinArchitecture current() { return AARCH64; }
    @Substitute static boolean isAARCH64() { return true; }
    @Substitute static boolean isX64() { return false; }
}

/// Select the Apple Silicon linker in the image while HotSpot keeps its host ABI.
@TargetClass(className = "jdk.internal.foreign.CABI")
final class DarwinCABI {
    @Alias private static DarwinCABI MAC_OS_AARCH_64;

    @Substitute
    static DarwinCABI current() {
        return MAC_OS_AARCH_64;
    }
}

@TargetClass(className = "jdk.internal.foreign.abi.aarch64.macos.MacOsAArch64Linker")
final class MacLinker {
    @Alias static native MacLinker getInstance();
}

@TargetClass(className = "jdk.internal.foreign.abi.SharedUtils")
final class TargetLinker {
    @Substitute
    static Linker getSystemLinker() {
        return (Linker) (Object) MacLinker.getInstance();
    }
}

@TargetClass(className = "sun.nio.fs.MacOSXFileSystemProvider")
final class MacProvider {
    @Alias MacProvider() {}
}

@TargetClass(className = "sun.nio.ch.SelectorProviderImpl")
final class SelectorImpl {}

@TargetClass(className = "sun.nio.ch.KQueueSelectorProvider")
final class KQueueProvider {
    @Alias KQueueProvider() {}
}

/// Initialize the target selector at application startup.
final class DarwinProviders {
    static final SelectorImpl SELECTOR = (SelectorImpl) (Object) new KQueueProvider();

    /// Native Image snapshots the compiler JVM's filename encoding. A Linux builder
    /// with the C locale uses ASCII, but Darwin paths always use UTF-8.
    public static final class FileNames implements Feature {
        @Override
        public void beforeAnalysis(BeforeAnalysisAccess access) {
            RuntimeSystemProperties.register("sun.jnu.encoding", "UTF-8");
            RuntimeSystemProperties.register("native.encoding", "UTF-8");
        }
    }
}

@TargetClass(className = "sun.nio.fs.UnixFileSystemProvider")
final class UnixProvider {}

@TargetClass(className = "sun.nio.fs.DefaultFileSystemProvider")
final class TargetDefaultFiles {
    @Substitute
    private static UnixProvider create() {
        return (UnixProvider) (Object) new MacProvider();
    }
}

@TargetClass(className = "sun.nio.ch.DefaultSelectorProvider")
final class TargetSelector {
    @Substitute
    static SelectorImpl get() {
        return DarwinProviders.SELECTOR;
    }
}

/// Native Image initializes SelectorProvider.Holder on the host. Route the
/// public entry point to the same target instance as the internal factory.
@TargetClass(SelectorProvider.class)
final class TargetSelectorLookup {
    @Substitute
    static SelectorProvider provider() {
        return (SelectorProvider) (Object) DarwinProviders.SELECTOR;
    }
}

@TargetClass(className = "sun.nio.ch.BsdAsynchronousChannelProvider")
final class BsdAsync {
    @Alias BsdAsync() {}
}

@TargetClass(className = "sun.nio.ch.DefaultAsynchronousChannelProvider")
final class TargetAsync {
    @Substitute
    static AsynchronousChannelProvider create() {
        return (AsynchronousChannelProvider) (Object) new BsdAsync();
    }
}

@TargetClass(className = "sun.nio.ch.Poller")
final class Poller {}

@TargetClass(className = "sun.nio.ch.KQueuePoller")
final class KQueuePoller {
    @Alias KQueuePoller(boolean subPoller, boolean read) throws IOException {}
}

@TargetClass(className = "sun.nio.ch.DefaultPollerProvider")
final class TargetPollers {
    @Substitute
    Poller readPoller(boolean subPoller) throws IOException {
        return (Poller) (Object) new KQueuePoller(subPoller, true);
    }

    @Substitute
    Poller writePoller(boolean subPoller) throws IOException {
        return (Poller) (Object) new KQueuePoller(subPoller, false);
    }
}
