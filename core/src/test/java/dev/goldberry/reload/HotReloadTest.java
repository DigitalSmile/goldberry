package dev.goldberry.reload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;

/// The watcher itself.
///
/// Deliberately few tests, and generous ones. File watching is the least
/// deterministic thing in the toolkit — the JDK polls on macOS, editors write in
/// several steps, and filesystems coalesce events — so what is asserted here is
/// only what a watcher can actually promise: that a change is eventually noticed,
/// that it arrives on the executor it was given, and that stopping works. The
/// decisions worth pinning are in [ReloadableSourceTest], which needs no threads.
class HotReloadTest {

    /// Long enough for the JDK's polling `WatchService` on macOS, which has no
    /// kernel backend and can take seconds.
    private static final int TIMEOUT_SECONDS = 30;

    @TempDir
    Path directory;

    @Test
    @DisplayName("failed registration closes the service and its earlier directory watches")
    void failedRegistrationClosesService() throws IOException {
        var first = ReloadableSource.load(Files.writeString(directory.resolve("a"), "1"), Integer::parseInt);
        var folder = Files.createDirectory(directory.resolve("sub"));
        var second = ReloadableSource.load(Files.writeString(folder.resolve("b"), "2"), Integer::parseInt);
        Files.delete(second.file());
        Files.delete(folder);

        try (var service = FileSystems.getDefault().newWatchService()) {
            assertThrows(
                    IOException.class, () -> HotReload.start(service, List.of(first, second), Runnable::run, _ -> {}));
            assertThrows(ClosedWatchServiceException.class, service::poll);
        }
    }

    @Test
    @DisplayName("only watched names or lost events start or extend the quiet period")
    void filtersDirectoryEvents() {
        record Event<T>(Kind<T> kind, @Nullable T context) implements WatchEvent<T> {
            @Override
            public int count() {
                return 1;
            }
        }

        var names = Set.of(Path.of("app.css"), Path.of("ui.kdl"));
        var noise = new Event<>(StandardWatchEventKinds.ENTRY_MODIFY, Path.of("app.log"));
        var rename = new Event<>(StandardWatchEventKinds.ENTRY_CREATE, Path.of("ui.kdl"));
        var edit = new Event<>(StandardWatchEventKinds.ENTRY_MODIFY, Path.of("app.css"));
        var overflow = new Event<>(StandardWatchEventKinds.OVERFLOW, null);
        var unnamed = new Event<>(StandardWatchEventKinds.ENTRY_MODIFY, null);

        assertFalse(HotReload.affectsSources(names, List.of(noise)));
        assertFalse(HotReload.affectsSources(names, List.of(unnamed)));
        assertTrue(HotReload.affectsSources(names, List.of(noise, rename)));
        assertTrue(HotReload.affectsSources(names, List.of(edit)));
        assertTrue(HotReload.affectsSources(names, List.of(overflow)));
    }

    @Test
    @Timeout(TIMEOUT_SECONDS + 15)
    @DisplayName("an edit is noticed and applied on the given executor")
    void noticesAnEdit() throws Exception {
        var file = directory.resolve("app.css");
        Files.writeString(file, "button { color: red }");
        var source = ReloadableSource.load(file, css -> Stylesheet.parse(CascadeLayer.APPLICATION, css));

        var pending = new CompletableFuture<Runnable>();
        var applied = new AtomicReference<@Nullable ReloadableSource<?>>();
        try (var _ = HotReload.watch(List.of(source), pending::complete, applied::set)) {
            var temp = Files.writeString(directory.resolve("app.tmp"), "button { color: blue }\ninput { color: red }");
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);

            var task = pending.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNull(applied.get());
            task.run();
            assertSame(source, applied.get());
            assertEquals(2, source.current().rules().size());
        }
    }

    @Test
    @Timeout(TIMEOUT_SECONDS + 15)
    @DisplayName("a broken edit does not reach the callback at all")
    void brokenEditIsNotApplied() throws IOException, InterruptedException {
        var file = directory.resolve("app.css");
        Files.writeString(file, "button { color: red }");
        var source = ReloadableSource.load(file, css -> Stylesheet.parse(CascadeLayer.APPLICATION, css));
        var good = source.current();

        var other = ReloadableSource.load(Files.writeString(directory.resolve("other"), "before"), String::strip);
        var checked = new CountDownLatch(1);
        var applications = new AtomicInteger();
        try (var _ = HotReload.watch(List.of(source, other), Runnable::run, changed -> {
            if (changed == other) {
                checked.countDown();
            } else {
                applications.incrementAndGet();
            }
        })) {
            Files.writeString(file, "button { color:");
            Files.writeString(other.file(), "after");
            assertTrue(checked.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(source.lastFailure().isPresent());
            assertEquals(0, applications.get(), "a broken file must not reach the callback");
            assertSame(good, source.current());
        }
    }

    @Test
    @DisplayName("watching nothing is refused rather than silently doing nothing")
    void refusesAnEmptyWatch() {
        assertThrows(IllegalArgumentException.class, () -> HotReload.watch(List.of(), Runnable::run, s -> {}));
    }

    @Test
    @Timeout(30)
    @DisplayName("close stops the watcher, and is idempotent")
    void closeStops() throws IOException {
        var file = directory.resolve("app.css");
        Files.writeString(file, "button { color: red }");
        var source = ReloadableSource.load(file, css -> Stylesheet.parse(CascadeLayer.APPLICATION, css));
        try (var service = FileSystems.getDefault().newWatchService()) {
            var reload = HotReload.start(service, List.of(source), Runnable::run, _ -> {});
            reload.close();
            reload.close();
            assertThrows(ClosedWatchServiceException.class, service::poll);
        }
    }
}
