package dev.goldberry.render.event;

import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.log.Logs;
import dev.goldberry.render.Backend;
import dev.goldberry.render.BackendException;
import dev.goldberry.render.web.WebViewEngine;

/// Drives a backend: drains queued UI work, pumps platform events, repeats.
///
/// The launcher makes one per backend and calls [#run] on the UI thread; it
/// returns when [#stop()] is called or the last window closes. An application
/// meets it through `Goldberry.async`, `Goldberry.ui()` and `host.after`, which
/// are [#supplyAsync], [#ui()] and [#after] behind a shorter name.
///
/// ## The threading rule
///
/// One thread runs the UI and nothing else runs on it. That thread is only ever
/// *waiting* — inside the platform's event queue — or *working* on something
/// short. Anything that could take longer than a frame belongs on a background
/// thread, and comes back through [#supplyAsync].
///
/// [#supplyAsync] runs work on a virtual thread and completes its future **on the
/// UI thread**, so every `thenAccept` downstream is already where it needs to be
/// to touch a window. That is the whole ceremony: no `invokeLater`, no manual
/// hand-off, no rule to remember about which callback runs where.
///
/// Virtual threads rather than a pool because the work this exists for is mostly
/// waiting — reading a file, fetching a resource — and a pool sized for
/// throughput is the wrong shape for that. Blocking a virtual thread costs a
/// continuation, not an OS thread.
///
/// ## What still blocks
///
/// Rasterization does not happen here. Blend2D rasterizes on its own worker
/// threads and the UI thread hands over a finished buffer, so a slow frame costs
/// a frame rather than the event loop.
///
/// Read more: [Windows, popups and the host](https://goldberry.dev/docs/guide/windows.html#threads).
public final class EventLoop implements AutoCloseable {

    private static final Logger LOG = Logs.of(EventLoop.class);

    /// How long a single pump waits before returning with nothing.
    ///
    /// Not a frame budget — the loop wakes on any event, and [Backend#wakeup()]
    /// interrupts it immediately. It is a heartbeat, so a missed wakeup costs a
    /// second of latency rather than a hang.
    private static final Duration IDLE_TIMEOUT = Duration.ofSeconds(1);

    /// The longest this loop may block while a web page is open — see
    /// [#webViewCapped].
    ///
    /// 8 ms rather than a frame's 16: the page is not painted by this loop, so
    /// this is how often its own engine is *allowed to run*, and halving a
    /// display's period is the usual floor for something that has to feel
    /// continuous through a sampler it does not control.
    private static final Duration WEB_VIEW_TIMEOUT = Duration.ofMillis(8);

    private final Backend backend;
    private final UiExecutor ui;
    private final ExecutorService background;
    private final Set<CompletableFuture<?>> pending = Collections.newSetFromMap(new IdentityHashMap<>());

    /// What [#after] has scheduled, timed against a clock in nanoseconds on an
    /// arbitrary origin — the same contract as [System#nanoTime()], which is
    /// what it is.
    ///
    /// **A seam, and it exists for the suite.** Every delay in the toolkit that a
    /// widget can see goes through [#after]: a tooltip's dwell, a hover-hold, a
    /// menu's safe triangle, a toast's stay. A test that wants to know what
    /// happens after one of them would otherwise have to *sleep*, proving
    /// absence by waiting. With a clock to move, a test moves it and calls
    /// [Backend#wakeup()]: the pump returns, the timers come due, and the answer
    /// arrives in a millisecond of wall time rather than the second the widget
    /// asked for.
    ///
    /// `nanoTime` in production, and the queue reads it nowhere else — `Duration`s
    /// are still `Duration`s and nothing in this class does arithmetic on a wall
    /// clock.
    private final TimerQueue timers;

    private volatile boolean running;
    private boolean closed;

    /// Whether [#turnWhileHeld] is running, which a turn never nests in.
    private boolean holding;

    public EventLoop(Backend backend) {
        this(backend, System::nanoTime);
    }

    /// An event loop whose clock is somebody else's, for a test that would
    /// otherwise have to sleep.
    ///
    /// Package-private rather than public, for the reason
    /// [dev.goldberry.render.event.EventLoop.Timer]'s
    /// constructor is: a scheduling internal does not belong in the toolkit's API
    /// for the sake of a test helper, and `TestClock` in this package is how a
    /// test reaches it.
    EventLoop(Backend backend, LongSupplier clock) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.timers = TimerQueue.nanos(clock);
        this.ui = new UiExecutor(backend::wakeup);
        this.background = Executors.newVirtualThreadPerTaskExecutor();
    }

    /// The queue onto the UI thread.
    public UiExecutor ui() {
        return ui;
    }

    /// Runs until [#stop()] or until every window has closed.
    ///
    /// @throws BackendException if called off the UI thread
    public void run(EventSink sink) {
        ui.requireUiThread();
        Objects.requireNonNull(sink, "sink");
        if (running) {
            throw new BackendException("the event loop is already running");
        }

        running = true;
        LOG.debug("event loop started on {}", Thread.currentThread().getName());
        try {
            while (running) {
                // Before the pump: work queued while the loop was blocked should
                // be visible to the frame this pump produces, not the next one.
                ui.drain();
                if (!running) {
                    break;
                }

                // Shortened when a timer is due sooner than the heartbeat, so a
                // 400ms tooltip delay does not wait a second for the pump to
                // return on an otherwise idle desktop.
                backend.pumpEvents(sink, nextTimeout());

                // A web page's engine has an event loop of its own that nothing
                // else drives — see WebViewEngine#pump. Free and library-free
                // when no page is open, which is nearly always.
                WebViewEngine.pump();

                fireDueTimers();

                // After: handlers post work too, and it should not wait for the
                // next platform event to arrive -- which, on an idle desktop, may
                // be never.
                ui.drain();

                if (backend.windows().isEmpty()) {
                    running = false;
                }
            }
        } finally {
            running = false;
            LOG.debug("event loop finished");
        }
    }

    /// One turn of this loop while the platform holds the UI thread: the work
    /// posted to the UI thread, the timers that are due, and the work they
    /// posted in turn, as [#run] does around a pump.
    ///
    /// For a backend whose platform does not return for a while and calls the
    /// toolkit back in the meantime: Windows' `DoDragDrop`, which runs a modal
    /// loop for as long as a drag out lasts. Without it, a posted result or a
    /// tooltip's delay waits for the drag to end.
    ///
    /// A turn inside a turn returns at once, so application code that makes
    /// the platform call back again cannot recurse.
    ///
    /// @throws BackendException if called off the UI thread
    public void turnWhileHeld() {
        ui.requireUiThread();
        if (holding) {
            return;
        }
        holding = true;
        try {
            ui.drain();
            fireDueTimers();
            ui.drain();
        } finally {
            holding = false;
        }
    }

    /// Runs `action` on the UI thread after `delay`.
    ///
    /// The loop's own timer, and it is the loop's because the loop is the thing
    /// that is asleep: a delay implemented by sleeping somewhere else would fire
    /// on time and then wait up to [#IDLE_TIMEOUT] for the pump to come back and
    /// notice. This shortens the pump instead.
    ///
    /// A `tooltip` shows after a delay, a submenu opens on hover-intent timing,
    /// and a toast stays for a while: all three wait here.
    ///
    /// UI thread only. Work that arrives from elsewhere goes through [#ui()],
    /// which is the one door in.
    ///
    /// @param delay  how long to wait; zero or negative fires on the next
    ///               iteration rather than immediately, because "later" is the
    ///               only thing a caller can mean by asking a loop
    /// @param action what to run, on the UI thread
    /// @return a handle that cancels it
    public Timer after(Duration delay, Runnable action) {
        ui.requireUiThread();
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(action, "action");
        var timer = timers.after(delay, action);
        // The loop may be parked in `pumpEvents` with a timeout longer than this
        // delay -- which is the ordinary case, since the heartbeat is a second.
        backend.wakeup();
        return timer;
    }

    /// How long the next pump may block for: the heartbeat, or the wait until the
    /// earliest timer, whichever is sooner.
    /// Package-private rather than private so that [EventLoopWebViewTest] can ask
    /// what the loop would wait for without running it. The web view cap below is
    /// the one thing in this class that changes a wait for a reason outside it.
    Duration nextTimeout() {
        var next = timers.nextDueNanos();
        if (next.isEmpty()) {
            return webViewCapped(IDLE_TIMEOUT);
        }
        var remaining = next.getAsLong() - timers.nowNanos();
        return remaining <= 0
                ? Duration.ZERO
                : webViewCapped(Duration.ofNanos(Math.min(remaining, IDLE_TIMEOUT.toNanos())));
    }

    /// Shortens a wait while a web page is open.
    ///
    /// **Nothing wakes this loop when WebKit has work to do.** A page's engine
    /// runs on GLib's main context, which [WebViewEngine#pump()] drains once per
    /// iteration — and an iteration can be parked in `pumpEvents` for the full
    /// one-second heartbeat, because SDL has no events on an idle desktop and
    /// does not know the page has any. A page serviced once a second does not
    /// scroll, does not animate and barely loads.
    ///
    /// So while a page is open the wait is capped at [#WEB_VIEW_TIMEOUT]. That is
    /// a real cost — the loop wakes 125 times a second doing nothing else — and it
    /// is deliberately paid only for as long as a page is actually open, which is
    /// what makes it invisible to every application that never opens one. Zero
    /// would be the obvious alternative and is a busy loop.
    ///
    /// The honest fix is a wakeup from GLib's side, which means a file descriptor
    /// from `g_main_context_get_poll_func` handed to SDL — and SDL has no API for
    /// waiting on somebody else's descriptor.
    private Duration webViewCapped(Duration timeout) {
        if (!WebViewEngine.hasOpenPages()) {
            return timeout;
        }
        return timeout.compareTo(WEB_VIEW_TIMEOUT) <= 0 ? timeout : WEB_VIEW_TIMEOUT;
    }

    /// Runs whatever is due, and drops it, in the order it was due — the
    /// rules are [TimerQueue#fireDue()]'s.
    private void fireDueTimers() {
        timers.fireDue();
    }

    /// One pending [#after].
    ///
    /// A class rather than a `Future`: the only thing a caller ever does with one
    /// is cancel it, and a hover that ends before the delay is up cancels one on
    /// every pointer move.
    public static final class Timer {

        /// Pending, and then one of the two ways of being over.
        ///
        /// Three states rather than a `cancelled` flag, so a timer that has
        /// *fired* does not answer "still going to fire": `TimerQueue.fireDue` removes
        /// it from the list without telling it anything, which is why the timer
        /// has to know for itself.
        private enum State {
            PENDING,
            FIRED,
            CANCELLED
        }

        private final long dueNanos;
        private final Runnable action;
        private State state = State.PENDING;

        /// Package-private rather than private, so that a test fixture in this
        /// package can hand one out for a fake event loop — the same privilege
        /// `TestFrames` has over `Frame`'s constructor, and for the same reason:
        /// widening it to public would put a scheduling internal in the toolkit's
        /// API for the sake of a test helper.
        Timer(long dueNanos, Runnable action) {
            this.dueNanos = dueNanos;
            this.action = action;
        }

        long dueNanos() {
            return dueNanos;
        }

        /// Runs the action if nothing has cancelled it, and says whether it did.
        ///
        /// Marked before the action rather than after it, so a handler asking
        /// `isPending()` about its own timer is told the truth: it is firing,
        /// not waiting.
        boolean fire() {
            if (state != State.PENDING) {
                return false;
            }
            state = State.FIRED;
            action.run();
            return true;
        }

        /// Stops it firing. Idempotent, and harmless after it already has — a
        /// timer that has fired stays fired rather than becoming cancelled,
        /// because cancelling something that already happened is not a thing that
        /// happened.
        public void cancel() {
            if (state == State.PENDING) {
                state = State.CANCELLED;
            }
        }

        /// Whether it is still going to fire.
        ///
        /// False once it has fired and false once it is cancelled: those are the
        /// two ways of not being going to fire, and a caller asking this question
        /// wants one answer for both.
        public boolean isPending() {
            return state == State.PENDING;
        }
    }

    /// Asks the loop to finish after the current iteration.
    ///
    /// Safe from any thread: it sets a flag and wakes the loop, which is the one
    /// thing [Backend#wakeup()] promises to allow.
    public void stop() {
        running = false;
        backend.wakeup();
    }

    /// Whether [#run(EventSink)] is active and has not been asked to stop.
    public boolean isRunning() {
        return running;
    }

    /// Throws if the loop is already running.
    ///
    /// Lets a caller refuse before doing setup work that would be wasted, rather
    /// than discovering it inside [#run].
    public void requireNotRunning() {
        if (running) {
            throw new BackendException("the event loop is already running");
        }
    }

    /// Runs `work` on a virtual thread and completes the result on the UI thread.
    ///
    /// The returned future's callbacks therefore run where they can touch
    /// windows. Failures arrive the same way, as an exceptional completion rather
    /// than a stack trace on a thread nobody is watching. Closing the loop
    /// cancels any future whose result has yet to be delivered.
    @SuppressWarnings("UndefinedEquals") // The pending set compares futures by identity.
    public <T extends @Nullable Object> CompletableFuture<T> supplyAsync(Supplier<T> work) {
        Objects.requireNonNull(work, "work");
        var future = new CompletableFuture<T>();
        synchronized (pending) {
            if (closed) {
                throw new RejectedExecutionException("the event loop is closed");
            }
            pending.add(future);
            var _ = future.whenComplete((_, _) -> {
                synchronized (pending) {
                    pending.remove(future);
                }
            });
            background.execute(() -> {
                Runnable complete;
                try {
                    var value = work.get();
                    complete = () -> future.complete(value);
                } catch (Throwable t) {
                    complete = () -> future.completeExceptionally(t);
                }
                synchronized (pending) {
                    if (!closed && !future.isDone()) {
                        ui.execute(complete);
                    }
                }
            });
        }
        return future;
    }

    /// Runs `work` on a virtual thread, with nothing to return.
    ///
    /// The future completes with null, which is the only value a `Void` has.
    public CompletableFuture<@Nullable Void> runAsync(Runnable work) {
        Objects.requireNonNull(work, "work");
        return this.<@Nullable Void>supplyAsync(() -> {
            work.run();
            return null;
        });
    }

    /// Stops the loop and shuts down the background threads. Idempotent.
    ///
    /// Cancels pending futures on the calling thread without waiting for the
    /// workers to finish. The UI can no longer deliver their results.
    @Override
    public void close() {
        List<CompletableFuture<?>> unfinished;
        synchronized (pending) {
            if (closed) {
                return;
            }
            closed = true;
            running = false;
            unfinished = List.copyOf(pending);
            pending.clear();
            background.shutdownNow();
        }
        for (var future : unfinished) {
            future.cancel(false);
        }
    }
}
