package dev.goldberry.natives.desktop.shortcuts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(15)
class HotkeyWorkerTest {

    @Test
    void eventFailureRefusesQueuedAndLaterBinds() throws InterruptedException {
        try (var worker = new Worker()) {
            worker.connection.complete(true);
            assertTrue(worker.start());
            worker.waiting.await();

            var keys = List.of(new Hotkey("talk", "Talk", HotkeyKey.SPACE, Hotkey.CTRL));
            var queued = worker.bind(keys, worker);
            worker.closed.await();
            var later = worker.bind(keys, worker);
            for (var outcome : List.of(queued, later)) {
                assertTrue(outcome.isDone());
                var refusal = assertInstanceOf(
                        HotkeyOutcome.Refused.class, outcome.join().getFirst());
                assertEquals("talk", refusal.id());
                assertEquals(HotkeyOutcome.Refusal.UNSUPPORTED, refusal.reason());
            }
        }
    }

    @Test
    void interruptedStartClosesALateConnectionWithoutWaitingForEvents() throws InterruptedException {
        try (var worker = new Worker()) {
            Thread.currentThread().interrupt();
            var started = worker.start();
            assertTrue(Thread.interrupted());
            assertFalse(started);

            worker.connection.complete(true);
            assertTrue(worker.wakeup.isDone());
            worker.closed.await();
            assertEquals(1, worker.waiting.getCount());
        }
    }

    private static final class Worker extends HotkeyWorker implements HotkeyListener {
        final CompletableFuture<Boolean> connection = new CompletableFuture<>();
        final CountDownLatch waiting = new CountDownLatch(1);
        final CompletableFuture<Void> wakeup = new CompletableFuture<>();
        final CountDownLatch closed = new CountDownLatch(1);

        Worker() {
            super("test-hotkeys");
        }

        @Override
        public String name() {
            return "test";
        }

        @Override
        boolean openOnThread() {
            return connection.join();
        }

        @Override
        void awaitEvents() {
            waiting.countDown();
            wakeup.join();
            throw new IllegalStateException("event connection lost");
        }

        @Override
        void wake() {
            wakeup.complete(null);
        }

        @Override
        void bindOnThread(List<Hotkey> keys, HotkeyState state, CompletableFuture<List<HotkeyOutcome>> outcome) {
            throw new AssertionError("cannot register on a closed connection");
        }

        @Override
        void closeOnThread() {
            closed.countDown();
        }

        @Override
        public void pressed(String id) {}

        @Override
        public void released(String id) {}
    }
}
