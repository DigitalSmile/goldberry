package sun.nio.ch;

/// Only the Mac compiler reaches the lazy kqueue holder. The image uses epoll.
public final class DefaultSelectorProvider {
    private static final class Host {
        static final SelectorProviderImpl INSTANCE = new KQueueSelectorProvider();
    }

    public static SelectorProviderImpl get() {
        return Host.INSTANCE;
    }
}
