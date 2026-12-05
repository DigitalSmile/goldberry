package dev.goldberry.junit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import dev.goldberry.Goldberry;
import dev.goldberry.GoldberryTestAccess;
import dev.goldberry.render.backend.headless.HeadlessBackend;

@DisplayName("a test under HeadlessRuntime")
@ExtendWith(HeadlessRuntime.class)
class HeadlessRuntimeTest {

    @Test
    @DisplayName("installs a runtime on the test thread and queues UI tasks")
    void installsRuntime() {
        assertTrue(Goldberry.isUiThread(), "the installing thread is the UI thread");
        var queued = new AtomicBoolean();
        Goldberry.ui().execute(() -> queued.set(true));
        assertFalse(queued.get(), "nothing pumps the loop here, so a task is queued and not run");
        assertThrows(
                IllegalStateException.class,
                () -> GoldberryTestAccess.install(new HeadlessBackend()),
                "a second installation is refused while the extension's runtime is up");
    }

    @AfterAll
    static void runtimeWasShutDown() {
        assertFalse(Goldberry.isUiThread(), "the extension takes down the runtime after the test");
    }
}
