package dev.goldberry.mic;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.mic.source.SampleFormat;
import dev.goldberry.natives.NativeLibraryRequirement;
import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlSubsystem;

/// The real backend, on SDL's `disk` driver, whose recording device reads the
/// file `SDL_AUDIO_DISK_INPUT_FILE` names. Both the listener and the pull
/// buffer receive the signal from the file.
@DisplayName("Microphones, through SDL's disk driver")
class SdlMicrophonesTest {

    private static final int TIMEOUT_SECONDS = 30;
    private static final int INPUT_SECONDS = TIMEOUT_SECONDS + 1;
    // SDL can consume input before recording delivers a sample.
    private static final int INPUT_FRAMES = SampleFormat.VOICE.sampleRate() * INPUT_SECONDS;
    private static final float SIGNAL = 0.25f;

    @TempDir
    Path directory;

    /// Whether [#diskDriver] got as far as setting the hints. A skipped set-up
    /// has nothing to undo, and without the library `Sdl.get()` throws.
    private boolean hinted;

    @BeforeEach
    void diskDriver() throws IOException {
        NativeLibraryRequirement.enforce();
        assumeFalse(Sdl.get().wasInit().contains(SdlSubsystem.AUDIO), "something else holds the audio subsystem");
        var input = directory.resolve("microphone.raw");
        var samples = ByteBuffer.allocate(INPUT_FRAMES * Float.BYTES).order(ByteOrder.nativeOrder());
        for (var frame = 0; frame < INPUT_FRAMES; frame++) {
            samples.putFloat(SIGNAL);
        }
        Files.write(input, samples.array());
        Sdl.get().setHint("SDL_AUDIO_DRIVER", "disk");
        Sdl.get().setHint("SDL_AUDIO_DISK_INPUT_FILE", input.toString());
        hinted = true;
    }

    @AfterEach
    void defaultDriver() {
        if (!hinted) {
            return;
        }
        Sdl.get().setHint("SDL_AUDIO_DRIVER", "");
        Sdl.get().setHint("SDL_AUDIO_DISK_INPUT_FILE", "");
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, unit = TimeUnit.SECONDS)
    @DisplayName("delivers the disk driver's signal to a listener and a puller")
    void recordsTheFile() throws Exception {
        try (var microphones = Microphones.open()) {
            var devices = microphones.list();
            assertFalse(devices.isEmpty());
            var voice = RecordingSpec.voice();
            var spec = new RecordingSpec(voice.format(), voice.blockFrames(), Duration.ofSeconds(INPUT_SECONDS));
            var heard = new CompletableFuture<float[]>();
            try (var recording = microphones.record(devices.getFirst(), spec);
                    var _ = recording.onSamples(block -> {
                        if (!heard.isDone()) {
                            heard.complete(block.copy());
                        }
                    })) {
                var delivered = heard.get();
                assertEquals(spec.blockFrames(), delivered.length, "listener block size");
                for (var frame = 0; frame < delivered.length; frame++) {
                    assertEquals(SIGNAL, delivered[frame], 1e-6, "heard frame " + frame);
                }

                var pulled = FloatBuffer.allocate(spec.blockFrames());
                while (recording.read(pulled) == 0) {
                    Thread.sleep(5);
                }
                pulled.flip();
                for (var frame = 0; pulled.hasRemaining(); frame++) {
                    assertEquals(SIGNAL, pulled.get(), 1e-6, "pulled frame " + frame);
                }
                assertAll(
                        () -> assertInstanceOf(RecordingStatus.Active.class, recording.status()),
                        () -> assertEquals(0, recording.droppedFrames()));
            }
        }
        assertFalse(Sdl.get().wasInit().contains(SdlSubsystem.AUDIO), "every reference was released");
    }
}
