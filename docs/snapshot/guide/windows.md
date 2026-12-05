# Windows, popups and the host

## Secrets

On Windows, the Credential Manager shows the account name and a target that
encodes the service and account. A credential saved by an earlier Goldberry
version remains readable when its stored identity matches exactly. Use
`Keychain.delete(service, account)` to clear both the current credential and
any matching older copy.

## Opening links and one running copy

When two copies start together, the second gives the first a bounded time
to open its forwarding socket. If the first closes during that wait, the
second can acquire ownership and start normally.

## Threads

Call `Goldberry.shutdown()` on the UI thread when using the low-level
lifecycle. The owner can still shut down after a call from another thread
is rejected. The event loop handles queued UI work in batches so sustained
worker posts leave time for platform events.
