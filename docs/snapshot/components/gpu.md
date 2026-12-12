# GPU

### Uploads

Finish writing an `UploadBuffer` and unmap it before recording the upload.
Unmapping ends access for every thread. The byte offset and row length must
both be multiples of the texel size. For RGBA8, the second pixel starts at
byte 4. Wait for the GPU to finish reading before writing the same storage
again, or request fresh storage by cycling the buffer.

## Raster textures

Finish the `RasterTexture.paint` callback before painting the same tile
again, uploading it, closing it or submitting a frame that reads it.
The painter needs its view of the pixels until drawing has finished.

### A composited window paints in place too

When the device supports in-place painting, each frame borrows a view
of the window's upload memory. Presenting the frame ends that loan.
Acquire a new view before painting again. At the same size the window
keeps the pixels outside the damaged regions. Set `goldberry.gpu.inPlace=off`
to copy the damage from a separate CPU buffer instead.
