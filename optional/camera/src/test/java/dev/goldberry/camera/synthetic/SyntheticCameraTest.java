package dev.goldberry.camera.synthetic;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.camera.CameraFormat;
import dev.goldberry.camera.CameraInfo;
import dev.goldberry.camera.CameraPosition;
import dev.goldberry.camera.CameraStatus;
import dev.goldberry.media.picture.VideoPlanes;

@DisplayName("a synthetic camera")
class SyntheticCameraTest {

    private static VideoPlanes shown(SyntheticCamera camera) {
        return (VideoPlanes) camera.shownPicture().orElseThrow();
    }

    @Test
    @DisplayName("takes a picture per frame of the time it is advanced by, carrying the rest over")
    void advances() throws Exception {
        var camera = SyntheticCamera.of(64, 48);
        var told = new AtomicInteger();
        Runnable listener = told::incrementAndGet;
        var first = camera.onPicture(listener);
        camera.onPicture(listener);
        first.close();
        first.close();
        assertTrue(camera.shownPicture().isEmpty());
        assertEquals(3, camera.advance(Duration.ofMillis(100)));
        assertEquals(0, camera.advance(Duration.ofMillis(30)), "a little under a frame is owed");
        assertEquals(1, camera.advance(Duration.ofMillis(5)));
        assertAll(
                () -> assertEquals(4, camera.frames()),
                () -> assertEquals(4, told.get()),
                () -> assertEquals(100_000_000L, shown(camera).ptsNanos()));
    }

    @Test
    @DisplayName("closing or losing the camera from a picture callback stops the same advance")
    void stopDuringAdvance() {
        for (var lose : List.of(false, true)) {
            var camera = SyntheticCamera.of(32, 24);
            var shown = new AtomicInteger();
            camera.onPicture(() -> {
                shown.incrementAndGet();
                if (lose) {
                    camera.lose("disconnected");
                } else {
                    camera.close();
                }
            });

            assertEquals(1, camera.advance(Duration.ofMillis(100)));
            assertEquals(1, shown.get());
            assertEquals(1, camera.frames());
            assertEquals(0, camera.advance(Duration.ofSeconds(1)));
        }
    }

    private static SyntheticCamera active(CameraFormat format) {
        var info = new CameraInfo(0, "Test", CameraPosition.FRONT, List.of(format));
        return new SyntheticCamera(info, format, new CameraStatus.Active());
    }

    @Test
    @DisplayName("the sixtieth picture falls exactly at one second, however advances are divided")
    void sixtyFrames() {
        var format = CameraFormat.of(32, 24, 60);
        var whole = active(format);
        var split = active(format);
        assertEquals(60, whole.advance(Duration.ofSeconds(1)));
        assertEquals(59, split.advance(Duration.ofNanos(999_999_999)));
        assertEquals(1, split.advance(Duration.ofNanos(1)));
        assertEquals(983_333_333L, shown(whole).ptsNanos());
        assertEquals(shown(whole).ptsNanos(), shown(split).ptsNanos());
        assertEquals(60, split.advance(Duration.ofSeconds(1)));
        assertEquals(1_983_333_333L, shown(split).ptsNanos());
    }

    @Test
    @DisplayName("a frame is never early and the square restarts exactly at two seconds")
    void crossing() {
        var camera = SyntheticCamera.of(32, 24);
        assertEquals(0, camera.advance(Duration.ofNanos(33_333_333)));
        assertEquals(1, camera.advance(Duration.ofNanos(1)));
        var first = row(shown(camera), 8);
        assertEquals(60, camera.advance(SyntheticCamera.CROSSING));
        assertEquals(2_000_000_000L, shown(camera).ptsNanos());
        assertEquals(first, row(shown(camera), 8));
    }

    @Test
    @DisplayName("at 30000/1001 fps the thirtieth picture falls at 1001 ms")
    void fractionalRate() {
        var camera = active(new CameraFormat(32, 24, 30_000, 1_001, false));
        assertEquals(29, camera.advance(Duration.ofMillis(1_001).minusNanos(1)));
        assertEquals(1, camera.advance(Duration.ofNanos(1)));
        assertEquals(967_633_333L, shown(camera).ptsNanos());
    }

    @Test
    @DisplayName("an advance with too many pictures leaves the pending fraction untouched")
    void countOverflow() {
        var camera = active(CameraFormat.of(32, 24, Integer.MAX_VALUE));
        assertEquals(2, camera.advance(Duration.ofNanos(1)));
        assertThrows(ArithmeticException.class, () -> camera.advance(Duration.ofSeconds(2, 5)));
        assertEquals(2, camera.frames());
        assertEquals(2, camera.advance(Duration.ofNanos(1)));
    }

    @Test
    @DisplayName("a slow camera can reach the clock limit without wrapping")
    void clockOverflow() {
        var camera = active(new CameraFormat(32, 24, 1, Integer.MAX_VALUE, false));
        assertEquals(4, camera.advance(Duration.ofNanos(Long.MAX_VALUE - 1)));
        assertThrows(ArithmeticException.class, () -> camera.advance(Duration.ofNanos(2)));
        assertEquals(0, camera.advance(Duration.ofNanos(1)));
        assertEquals(4, camera.frames());
    }

    @Test
    @DisplayName("paints bars over a ramp in BT.709 limited range, the same for the same picture number")
    void card() {
        var camera = SyntheticCamera.of(70, 60);
        camera.advance(Duration.ofMillis(34));
        var picture = shown(camera);
        assertAll(
                () -> assertEquals(235, picture.sample(0, 2, 2), "white"),
                () -> assertEquals(32, picture.sample(0, 66, 2), "blue"),
                () -> assertEquals(16, picture.sample(0, 0, 55), "the ramp's black end"),
                () -> assertEquals(235, picture.sample(0, 69, 55), "and its white end"),
                () -> assertEquals(240, picture.sample(1, 68, 0), "blue's Cb"),
                () -> assertEquals(118, picture.sample(1, 69, 0), "blue's Cr"));

        var again = SyntheticCamera.of(70, 60);
        again.advance(Duration.ofMillis(10));
        again.advance(Duration.ofMillis(24));
        assertEquals(
                List.of(picture.sample(0, 30, 20), picture.sample(0, 5, 20)),
                List.of(shown(again).sample(0, 30, 20), shown(again).sample(0, 5, 20)));
    }

    @Test
    @DisplayName("moves its square across the bars")
    void moves() {
        var camera = SyntheticCamera.of(100, 60);
        camera.advance(Duration.ofMillis(34));
        var before = row(shown(camera), 20);
        camera.advance(Duration.ofMillis(500));
        assertNotEquals(before, row(shown(camera), 20));
    }

    private static List<Integer> row(VideoPlanes picture, int y) {
        var row = new ArrayList<Integer>();
        for (var x = 0; x < picture.width(); x++) {
            row.add(picture.sample(0, x, y));
        }
        return row;
    }

    @Test
    @DisplayName("takes no pictures until approved, none once denied, lost or closed, and says each change")
    void status() throws Exception {
        var camera = SyntheticCamera.asking(32, 24);
        var heard = new ArrayList<CameraStatus>();
        Consumer<CameraStatus> listener = heard::add;
        var first = camera.onStatus(listener);
        camera.onStatus(listener);
        first.close();
        first.close();
        assertEquals(0, camera.advance(Duration.ofSeconds(1)));
        camera.approve();
        assertEquals(30, camera.advance(Duration.ofSeconds(1)));
        camera.lose("pulled out");
        camera.approve();
        camera.close();
        assertAll(
                () -> assertEquals(0, camera.advance(Duration.ofSeconds(1))),
                () -> assertEquals(List.of(new CameraStatus.Active(), new CameraStatus.Lost("pulled out")), heard),
                () -> assertInstanceOf(CameraStatus.Lost.class, camera.status()));

        var refused = SyntheticCamera.asking(32, 24);
        refused.deny();
        assertInstanceOf(CameraStatus.Denied.class, refused.status());
    }

    @Test
    @DisplayName("closing from a status listener lets every listener hear Active before Closed")
    void closeDuringApproval() {
        var camera = SyntheticCamera.asking(32, 24);
        var heard = new ArrayList<CameraStatus>();
        var late = new ArrayList<CameraStatus>();
        camera.onStatus(status -> {
            if (status instanceof CameraStatus.Active) {
                camera.close();
                camera.onStatus(late::add);
            }
        });
        camera.onStatus(heard::add);

        camera.approve();

        assertEquals(List.of(new CameraStatus.Active(), new CameraStatus.Closed()), heard);
        assertTrue(late.isEmpty());
    }

    @Test
    @Timeout(10)
    @DisplayName("another thread can close during a callback without overtaking it")
    void concurrentClose() throws InterruptedException {
        var camera = SyntheticCamera.asking(32, 24);
        var heard = new CopyOnWriteArrayList<CameraStatus>();
        var entered = new CountDownLatch(1);
        var release = new CompletableFuture<Void>();
        camera.onStatus(status -> {
            if (status instanceof CameraStatus.Active) {
                entered.countDown();
                release.join();
            }
        });
        camera.onStatus(heard::add);

        var approval = Thread.startVirtualThread(camera::approve);
        try {
            entered.await();
            Thread.startVirtualThread(camera::close).join();
            assertInstanceOf(CameraStatus.Closed.class, camera.status());
            assertTrue(heard.isEmpty());
        } finally {
            release.complete(null);
        }
        approval.join();
        assertEquals(List.of(new CameraStatus.Active(), new CameraStatus.Closed()), heard);
    }

    @Test
    @DisplayName("faces the user, and refuses a compressed format")
    void describes() {
        assertEquals(CameraPosition.FRONT, SyntheticCamera.of(32, 24).info().position());
        var jpeg = new CameraFormat(32, 24, 30, 1, true);
        assertThrows(
                IllegalArgumentException.class,
                () -> new SyntheticCamera(
                        new CameraInfo(0, "", CameraPosition.BACK, List.of(jpeg)), jpeg, new CameraStatus.Active()));
    }
}
