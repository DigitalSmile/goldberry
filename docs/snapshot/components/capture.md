# Capture

## Opening a camera

`Camera.close()` asks the capture thread to stop. The thread releases the
device after the current read and picture callbacks finish. If you call
`close()` from a picture callback, it returns before the device is released.
The same can happen if the wait times out or is interrupted.

`Camera.onStatus` delivers changes in order. If one listener closes
the camera on `Active`, the others receive `Active` before `Closed`.
Use the callback argument for that change. Reading `camera.status()`
can already give the newer state.

## Recording

`RecordingSpec.withBlock(duration)` accepts a duration of at least one
frame and at most one second. It rounds down to whole frames. Choose a
buffer that holds at least one block and fits all channels in one Java
array of samples.

Each call to `SampleBlock.samples()` gives you a read-only view of the
whole block, starting at position zero. Reading from it or changing its
limit leaves other listeners' views alone. Call `SampleBlock.copy()` to
keep the samples after your callback returns.

`Recording.close()` asks the capture thread to stop. The thread releases
the microphone when the current read or callback finishes. If you call
`close()` from a sample callback, it returns before the device is released.
The same can happen if the wait times out or is interrupted.

If a `Recording.onStatus` listener resumes a paused recording, the other
listeners receive `Paused` before `Active`. Use the callback argument
for that change. Reading `recording.status()` can already give the newer
state.

## Testing without a camera

At 60 fps, advancing by one second delivers 60 pictures, whether you
advance once or in smaller steps. The first picture has timestamp zero.
If a picture listener closes the camera or calls `lose`, the advance
ends with that picture and returns the number shown.

## Testing without a microphone

`SyntheticSource.advance` carries even fractions of a sample frame into
the next call. At 44,100 Hz with 441 frames per block, ten 1 ms steps
deliver the same block as one 10 ms step. Its timestamp is 10,000,000 ns.
A negative step throws `IllegalArgumentException` and leaves the clock
unchanged.
