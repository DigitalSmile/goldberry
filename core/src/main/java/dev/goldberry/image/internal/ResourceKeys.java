package dev.goldberry.image.internal;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Process-local identifiers for the few classes and loaders that own image resources.
/// An identity hash alone can collide, and storing owners in the cache would keep plugins alive.
public final class ResourceKeys {

    private record Owner(WeakReference<Object> reference, long id) {}

    private static final List<Owner> OWNERS = new ArrayList<>();
    private static long next;

    private ResourceKeys() {}

    /// The loader to use for a markup or style resource when a request starts.
    public static ClassLoader loader(Class<?> fallback) {
        var loader = Thread.currentThread().getContextClassLoader();
        return loader == null ? fallback.getClassLoader() : loader;
    }

    /// Scopes a textual image key to the exact anchor class or class loader.
    public static long id(Object owner) {
        Objects.requireNonNull(owner, "owner");
        synchronized (OWNERS) {
            for (var iterator = OWNERS.iterator(); iterator.hasNext(); ) {
                var entry = iterator.next();
                var current = entry.reference().get();
                if (current == owner) {
                    return entry.id();
                }
                if (current == null) {
                    iterator.remove();
                }
            }
            OWNERS.add(new Owner(new WeakReference<>(owner), ++next));
            return next;
        }
    }
}
