package dev.goldberry.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.natives.sdl.SdlException;

@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SoundEffectsTest {

    @Test
    void copiesAndValidatesPcm() {
        var samples = new float[] {0.25f, -0.5f};
        var clip = SoundEffect.mono(samples);
        samples[0] = 1f;

        assertEquals(2, clip.frameCount());
        var pcm = clip.pcm();
        assertTrue(pcm.isDirect());
        assertTrue(pcm.isReadOnly());
        assertEquals(0.25f, pcm.getFloat());
        assertEquals(-0.5f, pcm.getFloat());
        assertEquals(0.25f, clip.pcm().getFloat());
        assertThrows(IllegalArgumentException.class, SoundEffect::mono);
        assertThrows(IllegalArgumentException.class, () -> SoundEffect.mono(1.1f));
        assertThrows(IllegalArgumentException.class, () -> SoundEffect.mono(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> SoundEffect.mono(new float[SoundEffect.SAMPLE_RATE + 1]));
    }

    @Test
    void playsInOrderAndReleasesOnTheSameVirtualThread() throws InterruptedException {
        var output = new TestOutput();
        var opened = new AtomicReference<Thread>();
        var player = new SoundEffects(() -> {
            opened.set(Thread.currentThread());
            return output;
        });
        try (player) {
            assertTrue(player.play(SoundEffect.mono(0.25f)));
            assertTrue(player.play(SoundEffect.mono(-0.5f)));
            var first = output.next();
            var second = output.next();
            assertEquals(0.25f, first.sample());
            assertEquals(-0.5f, second.sample());
            assertTrue(first.thread().isVirtual());
            assertSame(opened.get(), first.thread());
            assertSame(first.thread(), second.thread());
        }
        assertSame(opened.get(), output.closedBy.get());
        player.close();
        assertFalse(player.play(SoundEffect.mono(0f)));
    }

    @Test
    void retriesAnUnavailableDeviceOnTheNextCue() throws InterruptedException {
        var calls = new AtomicInteger();
        var output = new TestOutput();
        try (var player = new SoundEffects(() -> {
            if (calls.getAndIncrement() == 0) {
                throw new SdlException("SDL_OpenAudioDeviceStream", "no device");
            }
            return output;
        })) {
            assertTrue(player.play(SoundEffect.mono(1f)));
            assertTrue(player.play(SoundEffect.mono(-1f)));
            assertEquals(-1f, output.next().sample());
            assertEquals(2, calls.get());
        }
    }

    @Test
    void pendingInputIsBoundedWhileTheDeviceOpens() throws InterruptedException {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var player = new SoundEffects(() -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        })) {
            try {
                var clip = SoundEffect.mono(0f);
                assertTrue(player.play(clip));
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                for (int i = 0; i < 4; i++) {
                    assertTrue(player.play(clip));
                }
                assertFalse(player.play(clip));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void keepsAtMostOneSecondInTheDeviceQueue() throws InterruptedException {
        var output = new TestOutput();
        output.queued = SoundEffect.SAMPLE_RATE - 1;
        try (var player = new SoundEffects(() -> output)) {
            assertTrue(player.play(SoundEffect.mono(0.25f, 0.5f)));
            assertTrue(player.play(SoundEffect.mono(-1f)));
            assertEquals(-1f, output.next().sample());
        }
    }

    private record Write(float sample, Thread thread) {}

    private static final class TestOutput implements SoundEffects.Output {
        private final LinkedBlockingQueue<Write> played = new LinkedBlockingQueue<>();
        private final AtomicReference<Thread> closedBy = new AtomicReference<>();
        private long queued;

        Write next() throws InterruptedException {
            var write = played.poll(5, TimeUnit.SECONDS);
            assertNotNull(write);
            return write;
        }

        @Override
        public long queuedFrames() {
            return queued;
        }

        @Override
        public void put(ByteBuffer pcm) {
            played.add(new Write(pcm.getFloat(), Thread.currentThread()));
        }

        @Override
        public void close() {
            closedBy.set(Thread.currentThread());
        }
    }
}
