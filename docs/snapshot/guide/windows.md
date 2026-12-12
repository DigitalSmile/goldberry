# Windows, popups and the host

## The host

`host.capture(path)` and `--capture=` write a temporary PNG in the
destination directory and replace the target atomically. A failed write
leaves the last capture intact. Choose a filesystem that supports atomic
replacement and a directory where the application can create files.

Timer delays and deadlines must fit in signed 64-bit nanoseconds.
An overflowing positive delay or deadline raises `ArithmeticException`
before the timer enters the queue.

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

The second launch resolves file names in its own working directory. If
both directories contain `notes.txt`, the running window receives the
`file:` URI for the second launch's copy. Spaces in file names are preserved.
Flags and missing paths do not reach `onOpenUrl`.

Use `SingleInstance.acquire` and `onArguments` for raw command lines.
A handoff accepts up to 1,024 arguments and up to 1 MiB of UTF-8 per
argument. The sender rejects larger messages with `IllegalArgumentException`.
The receiver discards incomplete messages and closes a connection that
takes longer than two seconds to deliver its arguments.

## Threads

Call `Goldberry.shutdown()` on the UI thread when using the low-level
lifecycle. The owner can still shut down after a call from another thread
is rejected. The event loop handles queued UI work in batches so sustained
worker posts leave time for platform events.
