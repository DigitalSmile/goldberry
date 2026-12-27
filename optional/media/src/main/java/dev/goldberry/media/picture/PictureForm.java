package dev.goldberry.media.picture;

import dev.goldberry.media.MediaPlayer;

/// The form a player's pictures wait in, ready to draw.
///
/// The video thread prepares each picture it keeps before the decoder is called
/// again, since a decoded frame is borrowed. What it prepares depends on who
/// draws it. A view draws on the CPU by blitting BGRA, and a view that uploads
/// planes to the GPU converts them in a shader. A view says which it draws with
/// [MediaPlayer#attachView(PictureForm)], and the player decides from every view
/// attached to it ([MediaPlayer#pictureForm()]).
///
/// Read more: [`video-view`](https://goldberry.dev/docs/components/media.html#video-view).
public enum PictureForm {

    /// Premultiplied BGRA, converted by libyuv on the video thread: a
    /// [VideoPicture]. What CPU present blits, and what a player with no view
    /// attached keeps.
    CONVERTED,

    /// The decoded Y'CbCr planes of an opaque picture, copied into [VideoPlanes]
    /// for GPU upload. A view requesting planes must also draw a [VideoPicture].
    /// The engine always converts `I420A` pictures to preserve alpha. The queue
    /// may still hold converted pictures after a form change, and a CPU view
    /// attached to the same player keeps the form [#CONVERTED].
    PLANES
}
