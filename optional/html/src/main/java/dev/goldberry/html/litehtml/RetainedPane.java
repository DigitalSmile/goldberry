package dev.goldberry.html.litehtml;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Goldberry;
import dev.goldberry.content.ImageSource;
import dev.goldberry.html.litehtml.RetainedDocument.Hit;
import dev.goldberry.html.litehtml.RetainedDocument.Node;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.input.hit.Extent;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;

/// Owns the retained document lifecycle for a bounded HTML pane.
public final class RetainedPane implements Widget.Stateful {

    private static final AtomicLong DOCUMENT_IDS = new AtomicLong();
    private static final ImageSource NO_IMAGES = ImageSource.none();

    private final Input input;
    private final Supplier<Executor> ui;
    private final Consumer<String> link;
    private final Consumer<Snapshot> snapshot;
    private final Consumer<Throwable> failure;
    private final Consumer<CompletionStage<@Nullable Void>> mount;

    private RetainedPane(
            Input input,
            Supplier<Executor> ui,
            Consumer<String> link,
            Consumer<Snapshot> snapshot,
            Consumer<Throwable> failure,
            Consumer<CompletionStage<@Nullable Void>> mount) {
        this.input = input;
        this.ui = ui;
        this.link = link;
        this.snapshot = snapshot;
        this.failure = failure;
        this.mount = mount;
    }

    /// Shows prepared HTML with the installed engine or platform classifier.
    public static RetainedPane of(String html) {
        return of(null, html, "");
    }

    /// Shows prepared HTML against an explicit engine library in the probe.
    public static RetainedPane of(@Nullable Path library, String html, String css) {
        var input = new Input(library, Objects.requireNonNull(html), Objects.requireNonNull(css), NO_IMAGES);
        return new RetainedPane(
                input,
                Goldberry::ui,
                _ -> {},
                _ -> {},
                problem -> System.getLogger(RetainedPane.class.getName())
                        .log(System.Logger.Level.ERROR, "litehtml layout failed", problem),
                _ -> {});
    }

    /// Sends the original link destinations to `handler`.
    public RetainedPane onLink(Consumer<String> handler) {
        return new RetainedPane(input, ui, Objects.requireNonNull(handler), snapshot, failure, mount);
    }

    /// Resolves prepared images by name on the layout worker. Return null for an unavailable image.
    public RetainedPane images(ImageSource source) {
        var prepared = new Input(input.library(), input.html(), input.css(), Objects.requireNonNull(source));
        return new RetainedPane(prepared, ui, link, snapshot, failure, mount);
    }

    /// Observes an accepted raster and its interaction snapshot before the next paint.
    public RetainedPane onSnapshot(Consumer<Snapshot> observer) {
        return new RetainedPane(input, ui, link, Objects.requireNonNull(observer), failure, mount);
    }

    /// Observes failures for the current layout request.
    public RetainedPane onFailure(Consumer<Throwable> observer) {
        return new RetainedPane(input, ui, link, snapshot, Objects.requireNonNull(observer), mount);
    }

    /// At mount, supplies a stage that completes with `null` after owner-thread teardown.
    public RetainedPane onMount(Consumer<CompletionStage<@Nullable Void>> observer) {
        return new RetainedPane(input, ui, link, snapshot, failure, Objects.requireNonNull(observer));
    }

    RetainedPane dispatchOn(Executor executor) {
        return new RetainedPane(input, () -> executor, link, snapshot, failure, mount);
    }

    @Override
    public State<?> createState() {
        return new LayoutState();
    }

    private record Input(@Nullable Path library, String html, String css, ImageSource images) {

        boolean sameDocument(Input other) {
            return Objects.equals(library, other.library)
                    && html.equals(other.html)
                    && css.equals(other.css)
                    && images == other.images;
        }
    }

    private record Document(Input input, String prefix) {

        Document(Input input) {
            this(input, "litehtml-" + DOCUMENT_IDS.incrementAndGet() + "-");
        }

        Snapshot scope(Snapshot snapshot) {
            var nodes = snapshot.nodes().stream()
                    .map(node -> new Node(
                            prefix + node.id(),
                            node.parentId().isEmpty() ? "" : prefix + node.parentId(),
                            node.role(),
                            node.headingLevel(),
                            node.name(),
                            node.destination(),
                            node.regions()))
                    .toList();
            return new Snapshot(snapshot.image(), nodes, snapshot.width(), snapshot.height());
        }
    }

    private record Size(int width, int height) {

        boolean isEmpty() {
            return width <= 0 || height <= 0;
        }
    }

    private record Request(Document document, Size size) {}

    private record Layout(Request request, Snapshot snapshot) {}

    private static final class LayoutState extends State<RetainedPane> {

        private final ExecutorService worker = Executors.newSingleThreadExecutor(
                Thread.ofVirtual().name("litehtml-layout").factory());
        private final CompletableFuture<@Nullable Void> released = new CompletableFuture<>();

        // The native handle and its source belong to the layout worker.
        private @Nullable RetainedDocument retained;
        private @Nullable Layout laidOut;

        private @Nullable Document document;
        private @Nullable Size size;
        private @Nullable Request requested;
        private @Nullable Request presented;
        private @Nullable Snapshot snapshot;
        private boolean busy;

        @Override
        protected void initState() {
            document = new Document(widget().input);
            widget().mount.accept(released.minimalCompletionStage());
        }

        @Override
        protected void didUpdateWidget(RetainedPane previous) {
            if (!widget().input.sameDocument(previous.input)) {
                document = new Document(widget().input);
                snapshot = null;
                request();
            }
        }

        @Override
        public Widget build(BuildContext context) {
            var displayed = presented;
            return new DocumentView(snapshot, this::measured, point -> click(displayed, point), node -> {
                if (isCurrent(displayed)) {
                    follow(node.id(), node.destination(), true);
                }
            });
        }

        private void measured(Extent bounds) {
            var measured = new Size(Math.round(bounds.width()), Math.round(bounds.height()));
            if (!measured.equals(size)) {
                size = measured;
                request();
            }
        }

        private void request() {
            requested = size == null || size.isEmpty() ? null : new Request(Objects.requireNonNull(document), size);
            dispatch();
        }

        private void dispatch() {
            var next = requested;
            if (next == null || busy) {
                return;
            }
            busy = true;
            var ui = widget().ui.get();
            var _ = CompletableFuture.supplyAsync(() -> layout(next), worker)
                    .whenComplete((image, problem) -> ui.execute(() -> completed(next, image, problem)));
        }

        private Snapshot layout(Request request) {
            try {
                var target = request.document();
                var previous = laidOut;
                if (previous == null || previous.request().document() != target) {
                    closeDocument();
                    var input = target.input();
                    var library = input.library();
                    retained = new RetainedDocument(
                            library == null ? HtmlNativeLibrary.library() : library,
                            input.html(),
                            input.css(),
                            input.images());
                }
                var viewport = request.size();
                var snapshot = Objects.requireNonNull(retained).layout(viewport.width(), viewport.height());
                laidOut = new Layout(request, snapshot);
                return target.scope(snapshot);
            } catch (RuntimeException | Error problem) {
                try {
                    closeDocument();
                } catch (RuntimeException | Error closeProblem) {
                    problem.addSuppressed(closeProblem);
                }
                throw problem;
            }
        }

        private void completed(Request finished, @Nullable Snapshot image, @Nullable Throwable problem) {
            if (!isMounted()) {
                return;
            }
            busy = false;
            if (finished != requested) {
                dispatch();
            } else if (problem != null) {
                widget().failure.accept(problem);
            } else {
                var accepted = Objects.requireNonNull(image);
                setState(() -> {
                    presented = finished;
                    snapshot = accepted;
                });
                widget().snapshot.accept(accepted);
            }
        }

        private boolean isCurrent(@Nullable Request displayed) {
            return isMounted() && displayed != null && displayed == presented && displayed == requested;
        }

        private void click(@Nullable Request displayed, LogicalPoint point) {
            if (displayed == null || !isCurrent(displayed)) {
                return;
            }
            var ui = widget().ui.get();
            var _ = CompletableFuture.supplyAsync(() -> hit(displayed, point), worker)
                    .whenComplete((hit, problem) -> ui.execute(() -> clicked(displayed, hit, problem)));
        }

        private @Nullable Hit hit(Request displayed, LogicalPoint point) {
            var layout = laidOut;
            var probe = retained;
            return layout != null && layout.request() == displayed && probe != null
                    ? probe.hit(layout.snapshot(), point.x(), point.y())
                    : null;
        }

        private void clicked(Request displayed, @Nullable Hit hit, @Nullable Throwable problem) {
            if (isCurrent(displayed)) {
                if (problem != null) {
                    widget().failure.accept(problem);
                } else if (hit != null) {
                    follow(displayed.document().prefix() + hit.id(), hit.destination(), false);
                }
            }
        }

        private void follow(String id, String destination, boolean keyboard) {
            context().host().ifPresent(host -> host.focus(id, keyboard));
            widget().link.accept(destination);
        }

        @Override
        protected void dispose() {
            requested = null;
            worker.execute(() -> {
                try {
                    closeDocument();
                    released.complete(null);
                } catch (RuntimeException | Error problem) {
                    released.completeExceptionally(problem);
                }
            });
            worker.shutdown();
        }

        private void closeDocument() {
            var previous = retained;
            retained = null;
            laidOut = null;
            if (previous != null) {
                previous.close();
            }
        }
    }
}
