# Building an application

## Values

Each call to `subscribe` gives you a separate registration, even for the
same callback. Closing that subscription twice leaves the others active.
An update already being delivered uses the listeners it captured for that
change.

If a listener writes a second value to a property or a woven model, the
write takes effect immediately. The other listeners receive the first
change before the second. Use the callback argument for the value being
reported and `get()` for the latest value.
