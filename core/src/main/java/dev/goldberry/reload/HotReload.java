package dev.goldberry.reload;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.slf4j.Logger;

import dev.goldberry.log.Logs;

/// Watches files and re-applies them while the application is running.
///
/// Hot reload: markup and stylesheets are re-read at run time. Point it at a
/// stylesheet, edit the file, and the window restyles without restarting.
///
/// ## Threads
///
/// Watching blocks, so it happens on a daemon thread of its own. Applying does
/// **not** happen there — the callback is handed to the UI executor, because
/// everything it will touch (a window, a style, a box tree) is confined to the
/// UI thread. That is the whole reason this class takes an
/// [Executor]: a reload that restyled from a background thread would be a data
/// race that only shows up under an editor's autosave.
///
/// ## Debouncing
///
/// Saving a file is rarely one event. Editors truncate then write, or write a
/// temporary file and rename it, and a watcher reports each step — so a naive
/// reload parses an empty file, fails, and logs a scary message about markup the
/// author never wrote. Only changes to watched files and event queue overflows
/// start or extend the quiet period. After it, every source is checked.
///
/// ## A caveat worth knowing
///
/// On macOS the JDK's `WatchService` has no kernel backend and polls, so a change
/// can take a couple of seconds to be noticed. Nothing here can fix that; it is
/// mentioned because "hot reload is broken on my Mac" is otherwise a puzzle.
///
/// Read more: [Markup](https://goldberry.dev/docs/guide/markup.html#hot-reload).
public final class HotReload implements AutoCloseable {

    private static final Logger LOG = Logs.of(HotReload.class);

    /// How long to wait for the file to stop changing before reading it.
    private static final Duration QUIET_PERIOD = Duration.ofMillis(120);

    private final WatchService service;
    private final Map<WatchKey, Set<Path>> names = new HashMap<>();
    private final Thread watcher;
    private volatile boolean running = true;

    private HotReload(
            WatchService service,
            List<ReloadableSource<?>> sources,
            Executor executor,
            Consumer<ReloadableSource<?>> onReload) {
        this.service = service;
        this.watcher = Thread.ofPlatform()
                .daemon()
                .name("goldberry-hot-reload")
                .unstarted(() -> loop(sources, executor, onReload));
    }

    /// Watches every source and applies it on `executor` when it changes.
    ///
    /// @param sources  the files to watch, copied at startup. Each keeps its own last good value
    /// @param executor where the callback runs — [dev.goldberry.Goldberry#ui()]
    ///                 in an application
    /// @param onReload given the source that changed, after its value has been
    ///                 updated
    public static HotReload watch(
            List<ReloadableSource<?>> sources, Executor executor, Consumer<ReloadableSource<?>> onReload) {

        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(onReload, "onReload");
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("nothing to watch");
        }

        try {
            return start(FileSystems.getDefault().newWatchService(), sources, executor, onReload);
        } catch (IOException e) {
            throw new UncheckedIOException("could not watch for changes", e);
        }
    }

    static HotReload start(
            WatchService service,
            List<ReloadableSource<?>> sources,
            Executor executor,
            Consumer<ReloadableSource<?>> onReload)
            throws IOException {
        try {
            var watched = List.copyOf(sources);
            var reload = new HotReload(service, watched, executor, onReload);
            // Paths to the same directory can share a key, even through an alias.
            for (var source : watched) {
                var file = source.file().toAbsolutePath();
                var directory = Objects.requireNonNull(file.getParent());
                var key = directory.register(
                        service, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE);
                reload.names.computeIfAbsent(key, _ -> new HashSet<>()).add(file.getFileName());
            }
            reload.watcher.start();
            return reload;
        } catch (IOException | RuntimeException | Error failure) {
            // Suppress any close failure on the original startup exception.
            try (service) {
                throw failure;
            }
        }
    }

    private boolean changed(WatchKey key) {
        var events = key.pollEvents();
        key.reset();
        return affectsSources(Objects.requireNonNull(names.get(key)), events);
    }

    static boolean affectsSources(Set<Path> names, List<WatchEvent<?>> events) {
        for (var event : events) {
            if (event.kind() == StandardWatchEventKinds.OVERFLOW
                    || (event.context() instanceof Path path && names.contains(path))) {
                return true;
            }
        }
        return false;
    }

    private void loop(List<ReloadableSource<?>> sources, Executor executor, Consumer<ReloadableSource<?>> onReload) {

        while (running) {
            try {
                if (!changed(service.take())) {
                    continue;
                }

                var deadline = System.nanoTime() + QUIET_PERIOD.toNanos();
                while (running) {
                    var remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    var more = service.poll(remaining, TimeUnit.NANOSECONDS);
                    if (more == null) {
                        break;
                    }
                    if (changed(more)) {
                        deadline = System.nanoTime() + QUIET_PERIOD.toNanos();
                    }
                }

                for (var source : sources) {
                    if (!running) {
                        return;
                    }
                    if (source.reload().isPresent()) {
                        LOG.info("reloaded {}", source.file().getFileName());
                        executor.execute(() -> apply(onReload, source));
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (ClosedWatchServiceException e) {
                return;
            } catch (RuntimeException e) {
                // The watcher thread outliving one bad reload matters more than
                // the reload: dying here means no further edits are noticed and
                // nothing says why.
                LOG.warn("hot reload failed", e);
            }
        }
    }

    private static void apply(Consumer<ReloadableSource<?>> onReload, ReloadableSource<?> source) {
        try {
            onReload.accept(source);
        } catch (RuntimeException e) {
            // This runs on the UI thread. Letting it out would end the event
            // loop -- the window would close because somebody saved a file.
            LOG.warn("applying the reload of {} failed", source.file().getFileName(), e);
        }
    }

    /// Stops watching. Idempotent.
    @Override
    public void close() {
        running = false;
        try {
            service.close();
        } catch (IOException e) {
            LOG.debug("closing the watch service failed", e);
        }
        watcher.interrupt();
    }
}
