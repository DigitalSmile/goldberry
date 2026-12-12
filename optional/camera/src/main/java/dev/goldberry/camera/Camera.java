package dev.goldberry.camera;

import java.util.function.Consumer;

import dev.goldberry.camera.synthetic.SyntheticCamera;
import dev.goldberry.media.picture.PictureSource;

/// A camera taking pictures: a [PictureSource], newest first, which a
/// `camera-view` or any `picture-view` draws. An uncompressed mode's pictures
/// are NV12 planes; a compressed (Motion JPEG) mode's are decoded into BGRA
/// `VideoPicture`s on the camera's thread.
///
/// ```java
/// try (var cameras = Cameras.open();
///         var camera = cameras.open(CameraSpec.CALL)) {
///     return new CameraView(camera);
/// }
/// ```
///
/// A picture is borrowed as every source's is: its bytes stay as they are
/// until two more pictures have been shown after it. Listeners to
/// [#onPicture] and [#onStatus] are told on the camera's own thread.
///
/// Two kinds: a device the system lists, opened by [Cameras], and a
/// [SyntheticCamera] that paints a test pattern when it is advanced.
///
/// Read more: [Camera](https://goldberry.dev/docs/components/camera.html).
public sealed interface Camera extends PictureSource, AutoCloseable permits DeviceCamera, SyntheticCamera {

    /// The camera this is.
    CameraInfo info();

    /// The mode it was opened in.
    CameraFormat format();

    /// Where it is now.
    CameraStatus status();

    /// How many frames the camera sent that could not be shown: a Motion JPEG
    /// frame cut short or corrupt, which is dropped while the camera goes on.
    /// Zero for a camera in an uncompressed mode.
    long droppedFrames();

    /// Tells `listener` each change in order, until the subscription is closed.
    /// The thread delivering a change finishes its listener list before
    /// delivering a nested or concurrent change. [#status()] can already
    /// reflect the newer state.
    ///
    /// @return what removes the listener
    AutoCloseable onStatus(Consumer<? super CameraStatus> listener);

    /// Requests a stop. The capture thread releases the device after its
    /// current read and callbacks finish. This method can return sooner
    /// when called from a callback or when the wait times out or is interrupted.
    /// Closing again is harmless. A camera lost or denied stays so.
    @Override
    void close();
}
