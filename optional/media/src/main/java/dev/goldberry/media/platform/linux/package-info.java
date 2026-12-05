/// GStreamer behind the Decoder SPI: the H.264, HEVC, AAC, AC-3 and E-AC-3
/// decoders a Linux system has installed.
///
/// Not exported. Three layers, as on macOS:
///
/// - **bindings**, hand-written FFM over `libgstreamer-1.0`, `libgstapp-1.0`,
///   `libgstvideo-1.0` and `libglib-2.0`
///   ([dev.goldberry.media.platform.linux.ffm.GstLibrary] says
///   how they are linked), bound once per process by
///   [dev.goldberry.media.platform.linux.ffm.GStreamer], which
///   checks the struct offsets against the loaded library first
///   ([dev.goldberry.media.platform.linux.ffm.GstLayout]);
/// - **the decoders**: a pipeline per track, `appsrc ! parser ! decoder !
///   converter ! appsink`, with the decoder GStreamer ranks highest, driven from
///   the Engine's decode thread with no callback;
/// - **pure Java** the decoders need and a test can check without GStreamer:
///   the caps and pipeline descriptions, the frame layouts and the colour.
///
/// Null-marked.
///
/// Read more: [Bringing a codec](https://goldberry.dev/docs/components/media.html#bringing-a-codec).
@NullMarked
package dev.goldberry.media.platform.linux;

import org.jspecify.annotations.NullMarked;
