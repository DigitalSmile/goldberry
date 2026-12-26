package dev.goldberry.example;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Goldberry;
import dev.goldberry.Host;
import dev.goldberry.bind.Subscription;
import dev.goldberry.example.nativeimage.NativeLibraryCheck;
import dev.goldberry.html.view.HtmlLayoutView;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.hit.HitTest;
import dev.goldberry.input.key.Key;
import dev.goldberry.input.key.Modifiers;
import dev.goldberry.render.backend.sdl3.Sdl3Backend;
import dev.goldberry.render.event.EventLoop.Timer;
import dev.goldberry.stats.PresentationTally;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widgets.text.Text;

/// Exercises the packaged Showcase on a desktop. The UI thread advances the
/// check after successful presents, including the frame requested by the
/// asynchronous HTML layout. Only a completed launch prints a success marker.
final class ShowcaseSmoke {

    private enum Step {
        OPEN_PREVIEW,
        ACTIVATE_LINK,
        CHECK_STATUS,
        DONE
    }

    private final String target;
    private final String path;
    private Step step = Step.OPEN_PREVIEW;
    private boolean verified;
    private @Nullable Subscription frames;
    private @Nullable Timer timeout;

    ShowcaseSmoke(String target, String path) {
        this.target = target;
        this.path = path;
    }

    /// Configure the desktop before SDL opens the first window. Reject a
    /// headless override even if another driver further down the list would work.
    static ShowcaseSmoke prepare(String[] args) {
        if (args.length != 3 || !(args[2].equals("cpu") || args[2].equals("gpu"))) {
            throw new IllegalArgumentException("Expected --smoke <target-id> <cpu|gpu>");
        }
        var drivers = desktopDrivers(args[1], System.getProperty("os.name"), System.getProperty("os.arch"));
        var requested = System.getProperty(Sdl3Backend.VIDEO_DRIVER_PROPERTY);
        checkDriver(drivers, requested);
        checkDriver(drivers, System.getenv("SDL_VIDEO_DRIVER"));
        checkDriver(drivers, System.getenv("SDL_VIDEODRIVER"));
        NativeLibraryCheck.verifyMediaAndVector();
        if (!HtmlLayoutView.isAvailable()) {
            throw new IllegalStateException("Showcase requires the native HTML classifier for " + args[1]);
        }
        System.setProperty(
                Sdl3Backend.VIDEO_DRIVER_PROPERTY,
                requested == null || requested.isBlank() ? String.join(",", drivers) : requested);
        System.setProperty("goldberry.gpu", args[2].equals("cpu") ? "off" : "auto");
        System.setProperty("goldberry.gpu.composite", "always");
        return new ShowcaseSmoke(args[1], args[2]);
    }

    static List<String> desktopDrivers(String target, String os, String arch) {
        var x64 = arch.equals("amd64") || arch.equals("x86_64");
        var arm = arch.equals("aarch64") || arch.equals("arm64");
        if (os.equals("Linux") && ((x64 && target.equals("linux-x64")) || (arm && target.equals("linux-aarch64")))) {
            return List.of("x11", "wayland");
        }
        if (os.equals("Mac OS X") && arm && target.equals("macos-aarch64")) {
            return List.of("cocoa");
        }
        if (os.startsWith("Windows") && x64 && target.equals("windows-x64")) {
            return List.of("windows");
        }
        throw new IllegalArgumentException("Expected " + target + ", got " + os + " " + arch);
    }

    static void checkDriver(List<String> drivers, @Nullable String requested) {
        if (requested != null && !requested.isBlank()) {
            for (var driver : requested.split(",", -1)) {
                if (!drivers.contains(driver)) {
                    throw new IllegalArgumentException("Expected a desktop video driver, got " + driver);
                }
            }
        }
    }

    void start(Host host) {
        var window = host.window();
        // This timer only bounds a stalled native worker or a window that never presents.
        timeout = host.after(Duration.ofSeconds(90), Goldberry::stop);
        frames = window.onFrame(_ -> {
            if (step != Step.DONE && advance(host)) {
                if (window.display().isEmpty() || window.isOccluded()) {
                    throw new IllegalStateException("Showcase is not visible on a desktop display");
                }
                checkPresentation(
                        path,
                        window.presentations(),
                        window.frames().presentSummary().frames());
                System.out.println(
                        "Showcase presentation " + window.presentations().describe());
                verified = true;
                Goldberry.stop();
            }
        });
    }

    void stop() {
        if (frames != null) {
            frames.close();
            frames = null;
        }
        if (timeout != null) {
            timeout.cancel();
            timeout = null;
        }
    }

    /// A GPU present carrying new pixels distinguishes an actual composite
    /// from a still frame. Falling back to CPU at any point fails the GPU lane.
    static void checkPresentation(String path, PresentationTally tally, long composites) {
        var passed = switch (path) {
            case "cpu" -> tally.cpuFrames() > 0 && tally.gpuFrames() == 0;
            case "gpu" -> tally.gpuFrames() > 0 && tally.cpuFrames() == 0 && composites > 0;
            default -> false;
        };
        if (!passed) {
            throw new IllegalStateException(
                    "Expected " + path + ", got " + tally.describe() + " with " + composites + " composites");
        }
    }

    boolean advance(Host host) {
        if (host.anchor("html-offline-fallback").isPresent()) {
            throw new IllegalStateException("The HTML preview fell back to widget rendering");
        }
        switch (step) {
            case OPEN_PREVIEW -> {
                enter(
                        host,
                        painted(host, "html-offline-open")
                                .orElseThrow(() -> new IllegalStateException("Missing offline preview button")));
                step = Step.ACTIVATE_LINK;
            }
            case ACTIVATE_LINK -> {
                // A window exposure can present the preceding frame before
                // the dialog mounts. Only a new layout can supply the pane.
                // A retained document scopes its IDs per mount. Locate the
                // projected native link by its role and accessible name.
                var link = painted(host, "html-offline-pane").stream()
                        .flatMap(ShowcaseSmoke::descendants)
                        .filter(element -> "litehtml-link".equals(element.type())
                                && element.widget() instanceof Semantics semantics
                                && semantics.role() == Role.BUTTON
                                && "Tide window".equals(semantics.accessibleName()))
                        .findFirst();
                if (link.isPresent()) {
                    enter(host, link.get());
                    step = Step.CHECK_STATUS;
                }
            }
            case CHECK_STATUS -> {
                var status = painted(host, "html-offline-status").map(Element::widget);
                if (status.orElse(null) instanceof Text text && text.resolved().startsWith("Tide window")) {
                    step = Step.DONE;
                }
            }
            case DONE -> {}
        }
        return step == Step.DONE;
    }

    private static Optional<Element> painted(Host host, String id) {
        return host.anchor(id)
                .filter(HitTest.Region::isVisible)
                .flatMap(region -> region.owner() instanceof Element owner ? Optional.of(owner) : Optional.empty());
    }

    private static Stream<Element> descendants(Element element) {
        return Stream.concat(Stream.of(element), element.children().stream().flatMap(ShowcaseSmoke::descendants));
    }

    // Use the window's actual focus traversal and the mounted widget's Enter
    // handler. No OS input is sent to other windows on a shared desktop.
    private static void enter(Host host, Element element) {
        var id = element.id();
        if (id == null || !(element.widget() instanceof Handles handler) || !host.focus(id, true)) {
            throw new IllegalStateException("Could not focus " + id);
        }
        var event = new KeyEvent(KeyEvent.Kind.PRESSED, Key.ENTER, Modifiers.NONE, false, element);
        handler.onKey(event);
        if (!event.isConsumed()) {
            throw new IllegalStateException("Enter was ignored by " + id);
        }
        host.repaint();
    }

    void finish() {
        if (!verified) {
            throw new IllegalStateException("Showcase stopped during " + step);
        }
        System.out.println("Goldberry Showcase passed: " + target + " " + path);
    }
}
