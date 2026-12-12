# Capture

## Opening a camera

`Camera.close()` asks the capture thread to stop. The thread releases the
device after the current read and picture callbacks finish. If you call
`close()` from a picture callback, it returns before the device is released.
The same can happen if the wait times out or is interrupted.

## Recording

Each call to `SampleBlock.samples()` gives you a read-only view of the
whole block, starting at position zero. Reading from it or changing its
limit leaves other listeners' views alone. Call `SampleBlock.copy()` to
keep the samples after your callback returns.

`Recording.close()` asks the capture thread to stop. The thread releases
the microphone when the current read or callback finishes. If you call
`close()` from a sample callback, it returns before the device is released.
The same can happen if the wait times out or is interrupted.
