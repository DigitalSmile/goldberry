# Audio and video

## Short UI sounds

An application can own a `SoundEffects` player from `dev.goldberry.audio`.
Create a `SoundEffect` from prepared mono PCM samples at 48 kHz, with at most
one second of values between −1 and 1. The clip takes its own copy of the
samples. Reuse it from an action.

```java
var effect = SoundEffect.mono(samples);
var effects = new SoundEffects();
// In the action that needs the cue:
effects.play(effect);
// When the application owner closes:
effects.close();
```

Create and close the player on the application main thread. Call `play` from
any thread. It reports whether the bounded queue accepted the clip. A worker
opens the default output and plays accepted clips in order. Closing discards
queued effects and releases the audio stream. Create the clip once so actions
can reuse it without copying samples each time.

The cue stream uses the same default output as Media playback. The audio
backend mixes the streams, and a microphone recording can stay open.

Open Showcase's **Audio** screen, then use **Short UI sounds → Play cue**.
The card generates a short tone, opens its player on the first press and
closes it when the screen leaves the widget tree. Try the button while the
screen's media player is running.

## Tracks, subtitles and the network

HTTP playback diagnostics show the server origin and, when available, the
HTTP status. Requests still use the full source URL, including any signature
required by the server.

`player.loadSubtitles(source)` accepts external SubRip and WebVTT files
up to 16 MiB. A larger file raises `IOException` and leaves the current
subtitles in place. The limit also applies when a server omits the size.

A server can deliver one file in several HTTP ranges. Playback requests
the next missing byte as each range finishes, even when the server has
yet to report the file size. These requests work with reconnects disabled.
A response that ends early still uses the reconnect policy.

WAV playback works on forward-only sources, including pipes with metadata
before the audio. If the writer leaves the audio size unset and the source
length is unknown, playback delivers all complete frames and drops any
incomplete final frame.

`player.hideSubtitles()` takes effect immediately, even if the player is
still reading a packet. A successful `player.loadSubtitles(file)` also
cancels a pending subtitle track selection. Cues from the previous track
cannot appear over the file's captions. If reading the file fails, the
previous choice stays in effect.

On live and forward-only streams, each incoming embedded caption retires
cues that have ended by the current playback position. Overlapping cues
remain visible until their own end times. Seekable recordings keep their
captions for backward seeks.

In SubRip and WebVTT files the player skips a cue with an overflowing
timestamp and continues at the next block. WebVTT `NOTE` blocks stay
hidden even when a comment contains a timing line.

## Bringing a codec

When seeking restarts the external FFmpeg decoder, timestamps and the
count of decoded frames start fresh. A packet without a timestamp cannot
inherit one from before the seek. If the new process ends without
decoding a frame, the player treats that as a decoder failure.
