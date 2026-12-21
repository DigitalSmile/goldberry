package dev.goldberry.prototype.linux;

import java.io.IOException;
import java.net.NetworkInterface;
import java.nio.channels.spi.AsynchronousChannelProvider;
import java.nio.channels.spi.SelectorProvider;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/// Native Image folds these predicates into the application. HotSpot keeps its Mac defaults.
@TargetClass(className = "jdk.internal.util.OperatingSystem")
final class LinuxOS {
    @Alias private static LinuxOS LINUX;
    @Substitute static LinuxOS current() { return LINUX; }
    @Substitute static boolean isMacOS() { return false; }
    @Substitute static boolean isLinux() { return true; }
}

/// Linux leaves interface selection to the kernel. The Mac implementation caches a host interface.
@TargetClass(className = "java.net.DefaultInterface")
final class TargetDefaultInterface {
    @Substitute static NetworkInterface getDefault() { return null; }
}

@TargetClass(className = "sun.nio.fs.UnixFileSystemProvider")
final class UnixProvider {}

@TargetClass(className = "sun.nio.fs.LinuxFileSystemProvider")
final class LinuxProvider {
    @Alias LinuxProvider() {}
}

@TargetClass(className = "sun.nio.fs.DefaultFileSystemProvider")
final class TargetDefaultFiles {
    @Substitute
    private static UnixProvider create() {
        return (UnixProvider) (Object) new LinuxProvider();
    }
}

@TargetClass(className = "sun.nio.ch.SelectorProviderImpl")
final class SelectorImpl {}

@TargetClass(className = "sun.nio.ch.EPollSelectorProvider")
final class EPollProvider {
    @Alias EPollProvider() {}
}

/// Both selector entry points use the same instance, created on Linux at application startup.
final class MacLinuxProviders {
    static final SelectorImpl SELECTOR = (SelectorImpl) (Object) new EPollProvider();
}

@TargetClass(className = "sun.nio.ch.DefaultSelectorProvider")
final class TargetSelector {
    @Substitute static SelectorImpl get() { return MacLinuxProviders.SELECTOR; }
}

@TargetClass(SelectorProvider.class)
final class TargetSelectorLookup {
    @Substitute static SelectorProvider provider() {
        return (SelectorProvider) (Object) MacLinuxProviders.SELECTOR;
    }
}

@TargetClass(className = "sun.nio.ch.LinuxAsynchronousChannelProvider")
final class LinuxAsync {
    @Alias LinuxAsync() {}
}

@TargetClass(className = "sun.nio.ch.DefaultAsynchronousChannelProvider")
final class TargetAsync {
    @Substitute static AsynchronousChannelProvider create() {
        return (AsynchronousChannelProvider) (Object) new LinuxAsync();
    }
}

@TargetClass(className = "sun.nio.ch.Poller")
final class Poller {}

@TargetClass(className = "sun.nio.ch.EPollPoller")
final class EPollPoller {
    @Alias EPollPoller(boolean subPoller, boolean read) throws IOException {}
}

@TargetClass(className = "sun.nio.ch.DefaultPollerProvider")
final class TargetPollers {
    @Substitute Poller readPoller(boolean subPoller) throws IOException {
        return (Poller) (Object) new EPollPoller(subPoller, true);
    }

    @Substitute Poller writePoller(boolean subPoller) throws IOException {
        return (Poller) (Object) new EPollPoller(subPoller, false);
    }
}
