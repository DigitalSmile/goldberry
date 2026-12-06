package dev.goldberry.rehearsal.litehtml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Application;
import dev.goldberry.Goldberry;
import dev.goldberry.Host;
import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.html.litehtml.RetainedPane;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.Column;

/// Opens the retained litehtml fixture in a real Goldberry window.
public final class RetainedViewApp implements Application, AutoCloseable {

    private static final String TITLE = "Retained litehtml";
    private static final LogicalSize WIDE = new LogicalSize(640, 300);
    private static final LogicalSize NARROW = new LogicalSize(320, 400);
    private static final Stylesheet STYLES = Stylesheet.parse(CascadeLayer.APPLICATION, """
        column.rehearsal-pane { width: 640px; height: 300px; flex-shrink: 0; }
        column.rehearsal-pane.narrow { width: 320px; height: 400px; }
        litehtml-link:focus-visible { outline: 2px solid #1642b0; }
        """);

    private final boolean checkResize;
    private final Property<Boolean> narrow = Property.of(false);
    private final RetainedPane view;
    private @Nullable Host host;
    private @Nullable Snapshot snapshot;
    private @Nullable LogicalSize wideWindow;
    private @Nullable CompletionStage<@Nullable Void> release;
    private @Nullable Throwable failure;
    private boolean resizeChecked;
    private int frames;

    private RetainedViewApp(Path library, String html, String css, boolean checkResize) {
        this.checkResize = checkResize;
        view = RetainedPane.of(library, html, css)
                .onLink(destination -> Objects.requireNonNull(host).title(TITLE + " — " + destination))
                .onSnapshot(completed -> snapshot = completed)
                .onFailure(this::fail)
                .onMount(closed -> release = closed);
    }

    public static void main(String[] args) throws IOException {
        try (var resource = ClassifierProbe.libraryResource()) {
            var directory = Files.createTempDirectory("goldberry-litehtml-view");
            var library = directory.resolve(ClassifierProbe.LIBRARY);
            try {
                Files.copy(resource, library);
                try (var application = new RetainedViewApp(
                        library,
                        fixture("links.html"),
                        fixture("links.css"),
                        Arrays.asList(args).contains("--check-resize"))) {
                    Goldberry.launch(application, args);
                    application.checkOutcome();
                }
            } finally {
                Files.deleteIfExists(library);
                Files.delete(directory);
            }
        }
    }

    private static String fixture(String name) throws IOException {
        try (var input = RetainedViewApp.class.getResourceAsStream(name)) {
            if (input == null) {
                throw new IOException("missing offline litehtml fixture " + name);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Override
    public String title() {
        return TITLE;
    }

    @Override
    public LogicalSize size() {
        return checkResize ? new LogicalSize(800, 480) : WIDE;
    }

    @Override
    public LogicalSize minimumSize() {
        return new LogicalSize(256, 192);
    }

    @Override
    public List<Stylesheet> stylesheets() {
        return List.of(STYLES);
    }

    @Override
    public void start(Host host) {
        this.host = host;
        host.window().onFrame(_ -> afterPaint(host));
        if (checkResize) {
            host.after(Duration.ofSeconds(5), () -> {
                var latest = snapshot;
                var viewport = latest == null ? "none" : latest.width() + "×" + latest.height();
                fail(new IllegalStateException(
                        "expected pane " + (narrow.get() ? NARROW : WIDE) + ", last snapshot " + viewport));
            });
        }
    }

    @Override
    public Widget root() {
        return checkResize ? new Column(List.of(new RehearsalPane(narrow, view)), Attributes.NONE) : view;
    }

    private void afterPaint(Host host) {
        frames++;
        var current = snapshot;
        if (!checkResize || current == null) {
            return;
        }
        var size = new LogicalSize(current.width(), current.height());
        if (!narrow.get() && WIDE.equals(size)) {
            if (!checkPlaybook(current, host, 1)) {
                return;
            }
            wideWindow = host.window().size();
            narrow.set(true);
        } else if (narrow.get() && NARROW.equals(size)) {
            if (!host.window().size().equals(wideWindow)) {
                fail(new IllegalStateException("the window changed size during the pane resize"));
            } else if (checkPlaybook(current, host, 2)) {
                resizeChecked = true;
                Goldberry.stop();
            }
        }
    }

    private boolean checkPlaybook(Snapshot current, Host host, int fragments) {
        if (current.nodes().stream()
                .filter(node -> node.destination().equals("../ops/readiness")
                        && node.regions().size() == fragments)
                .anyMatch(node -> host.focus(node.id(), true))) {
            return true;
        }
        fail(new IllegalStateException("expected a focusable playbook link with " + fragments + " fragment(s)"));
        return false;
    }

    private void fail(Throwable problem) {
        failure = problem;
        Goldberry.stop();
    }

    private void checkOutcome() {
        if (failure != null) {
            throw new IllegalStateException("retained litehtml view failed", failure);
        }
        if (checkResize && !resizeChecked) {
            throw new IllegalStateException("the retained document did not present its wrapped link after resize");
        }
        var last = snapshot;
        if (last == null) {
            System.out.printf("Retained litehtml view closed after %d frames while loading.%n", frames);
            return;
        }
        System.out.printf(
                "Retained litehtml view painted %d frames, last snapshot %dx%d.%n",
                frames, last.width(), last.height());
        if (checkResize) {
            System.out.printf("The window stayed at %s across the pane resize.%n", wideWindow);
        }
    }

    @Override
    public void close() {
        if (release != null) {
            release.toCompletableFuture().join();
        }
    }

    private record RehearsalPane(Observable<Boolean> narrow, Widget view) implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return narrow;
        }

        @Override
        public Widget build(BuildContext context) {
            var attributes = narrow.get()
                    ? Attributes.NONE.classes("rehearsal-pane", "narrow")
                    : Attributes.NONE.classes("rehearsal-pane");
            return new Column(List.of(view), attributes);
        }
    }
}
