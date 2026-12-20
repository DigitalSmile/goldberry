package sun.nio.ch;

/// Keep the compiler's selector behind a lazy field, outside the image.
public final class DefaultSelectorProvider {
    private static final class Host {
        static final SelectorProviderImpl INSTANCE = new EPollSelectorProvider();
    }

    public static SelectorProviderImpl get() {
        return Host.INSTANCE;
    }
}
