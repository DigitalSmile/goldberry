package dev.goldberry.bind;

/// A registration that can be undone.
///
/// [AutoCloseable] without the checked exception, so it works in
/// try-with-resources and as a field a `dispose()` calls. Each registration
/// is independent, even when a callback is registered twice. Closing a
/// subscription again leaves every other registration intact.
@FunctionalInterface
public interface Subscription extends AutoCloseable {

    /// Cancels the registration. Idempotent.
    @Override
    void close();
}
