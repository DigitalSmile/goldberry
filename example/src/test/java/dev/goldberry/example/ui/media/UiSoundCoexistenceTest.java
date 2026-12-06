package dev.goldberry.example.ui.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.audio.SoundEffect;
import dev.goldberry.audio.SoundEffects;
import dev.goldberry.example.capture.AudioClip;
import dev.goldberry.media.MediaPlayer;
import dev.goldberry.media.PlaybackState;
import dev.goldberry.media.io.Source;
import dev.goldberry.mic.Microphones;
import dev.goldberry.mic.RecordingSpec;
import dev.goldberry.mic.source.SampleFormat;
import dev.goldberry.natives.NativeLibraryRequirement;
import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlSubsystem;

class UiSoundCoexistenceTest {

    private static final int TIMEOUT_SECONDS = 20;
    private static final int SAMPLE_RATE = SoundEffect.SAMPLE_RATE;
    private static final float MEDIA = 0.125f;
    private static final float CUE = 0.25f;
    private static final float MIC = -0.5f;

    @Test
    @Timeout(TIMEOUT_SECONDS)
    void mixesRepeatedCuesWithMediaWhileRecording(@TempDir Path directory) throws Exception {
        NativeLibraryRequirement.enforce();
        var sdl = Sdl.get();
        assumeFalse(sdl.wasInit().contains(SdlSubsystem.AUDIO), "another test holds the audio subsystem");

        var input = directory.resolve("recording.raw");
        var output = directory.resolve("playback.raw");
        var wave = directory.resolve("media.wav");
        var frames = SAMPLE_RATE * (TIMEOUT_SECONDS + 1);
        var raw = ByteBuffer.allocate(frames * Float.BYTES).order(ByteOrder.nativeOrder());
        raw.asFloatBuffer().put(clip(frames, MIC));
        Files.write(input, raw.array());
        new AudioClip(clip(frames, MEDIA), SampleFormat.VOICE).writeWav(wave);

        var hints = Map.of(
                "SDL_AUDIO_DRIVER", "disk",
                "SDL_AUDIO_DISK_INPUT_FILE", input.toString(),
                "SDL_AUDIO_DISK_OUTPUT_FILE", output.toString());
        try {
            hints.forEach((name, value) -> assertTrue(sdl.setHint(name, value), name));
            var samples = new ArrayBlockingQueue<Float>(1);
            var playback = new CompletableFuture<PlaybackState>();
            try (var player = MediaPlayer.builder().build();
                    var _ = player.onStatus(status -> {
                        if (status.state() == PlaybackState.PLAYING || status.state() == PlaybackState.ERROR) {
                            playback.complete(status.state());
                        }
                    });
                    var microphones = Microphones.open();
                    var recording = microphones.record(RecordingSpec.voice());
                    var _ = recording.onSamples(block -> samples.offer(block.mono(0)))) {
                player.open(Source.of(wave));
                assertEquals(
                        PlaybackState.PLAYING,
                        playback.get(),
                        () -> player.status().toString());
                assertEquals(MIC, samples.take(), 1e-6f);
                try (var sounds = new SoundEffects()) {
                    var cue = SoundEffect.mono(clip(SAMPLE_RATE / 8, CUE));
                    assertTrue(sounds.play(cue));
                    assertTrue(sounds.play(cue));
                    // Let the device play through its cue queue before closing it.
                    var playedThrough = player.status().position().plusSeconds(1);
                    while (player.status().position().compareTo(playedThrough) < 0) {
                        Thread.sleep(10);
                    }
                }
                samples.clear();
                assertEquals(MIC, samples.take(), 1e-6f, "recording continues after the cue player closes");
                assertEquals(PlaybackState.PLAYING, player.status().state());
            }
            assertFalse(sdl.wasInit().contains(SdlSubsystem.AUDIO), "all three audio owners released their references");
            // SDL opens the disk output exclusively on Windows.
            assertEquals(2, mixedCues(output));
        } finally {
            hints.keySet().forEach(name -> sdl.setHint(name, ""));
        }
    }

    private static float[] clip(int frames, float sample) {
        var samples = new float[frames];
        Arrays.fill(samples, sample);
        return samples;
    }

    private static int mixedCues(Path output) throws IOException {
        var samples = ByteBuffer.wrap(Files.readAllBytes(output))
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        var cues = 0;
        var consecutive = 0;
        // A cue must be heard over the WAV, with its own silent tail between submissions.
        while (samples.hasRemaining()) {
            consecutive = Math.abs(samples.get() - (MEDIA + CUE)) < 1e-6f ? consecutive + 1 : 0;
            if (consecutive == SAMPLE_RATE / 25) {
                cues++;
            }
        }
        return cues;
    }
}
