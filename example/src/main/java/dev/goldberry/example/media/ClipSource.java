package dev.goldberry.example.media;

import java.io.IOException;
import java.net.URI;
import java.util.Set;

import dev.goldberry.example.capture.AudioClip;
import dev.goldberry.media.io.MediaIO;
import dev.goldberry.media.io.MediaIOProvider;
import dev.goldberry.media.io.Source;

/// One player's recording. Each open gives the decoder its own seekable
/// WAV in memory, including when an earlier playback is still closing.
///
/// [Media protocols](https://goldberry.dev/docs/components/media.html#tracks-subtitles-and-the-network)
public record ClipSource(AudioClip clip) implements MediaIOProvider {

    /// Resolved only by the player that owns the clip.
    public static final Source WAV = Source.of(URI.create("recording:///clip.wav"));

    @Override
    public Set<String> schemes() {
        return Set.of(WAV.scheme());
    }

    @Override
    public MediaIO open(Source source) throws IOException {
        if (!source.equals(WAV)) {
            throw new IOException("Unknown recording");
        }
        return new ShowcaseMedia.Bytes(clip.wav(), true);
    }
}
