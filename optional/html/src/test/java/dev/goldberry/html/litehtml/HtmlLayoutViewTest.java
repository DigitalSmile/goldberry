package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.input.key.Key;
import dev.goldberry.layout.Length;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.paint.Box;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;
import dev.goldberry.widgets.core.Column;

@Timeout(20)
class HtmlLayoutViewTest {

    private static final String PLAYBOOK = "Open the regional readiness playbook";

    @Test
    void coalescesPaneResizesInAnUnchangedSurfaceAndKeepsFocus() throws Exception {
        var driver = new Driver();
        var view = driver.view(resource("links.html"), resource("links.css"));
        var pane = Property.of(new Contents(view, 640, 300));

        try (var session = Offscreen.of(760, 480).session(new Column(new Pane(pane)))) {
            driver.nextDelivery().run();
            session.key(Key.TAB);
            var link = session.byRole(Role.BUTTON, PLAYBOOK).orElseThrow();
            assertSame(link, session.focused().orElseThrow());
            assertEquals(1, fragments(driver.last(), link.id()));

            pane.set(new Contents(view, 480, 340));
            session.frame();
            var stale = driver.nextDelivery();
            pane.set(new Contents(view, 400, 360));
            session.frame();
            pane.set(new Contents(view, 320, 400));
            session.key(Key.ENTER);
            assertTrue(driver.links.isEmpty());

            stale.run();
            assertEquals(1, driver.snapshots.size());
            driver.nextDelivery().run();
            var frame = session.frame();
            assertEquals(760, frame.width());
            assertEquals(480, frame.height());
            assertEquals(
                    List.of(640, 320),
                    driver.snapshots.stream().map(Snapshot::width).toList());
            assertEquals(400, driver.last().height());
            assertEquals(2, fragments(driver.last(), link.id()));
            assertSame(link, session.focused().orElseThrow());
            session.key(Key.ENTER);
            assertEquals(List.of("../ops/readiness"), driver.links);
        }
        driver.awaitRelease();
    }

    @Test
    void replacesDocumentIdentityAndDiscardsDeliveriesAfterUnmount() throws Exception {
        var driver = new Driver();
        var first = driver.view("<p><a id='shared' href='#old'>Old document</a></p>", "");
        var second = driver.view("<p><a id='shared' href='#new'>New document</a></p>", "");
        var pane = Property.of(new Contents(first, 400, 240));
        Runnable afterUnmount;

        try (var session = Offscreen.of(500, 300).session(new Column(new Pane(pane)))) {
            driver.nextDelivery().run();
            session.key(Key.TAB);
            var oldLink = session.focused().orElseThrow();

            pane.set(new Contents(first, 280, 240));
            session.frame();
            var obsolete = driver.nextDelivery();
            pane.set(new Contents(second, 280, 240));
            session.frame();
            assertFalse(oldLink.isMounted());
            obsolete.run();
            assertEquals(1, driver.snapshots.size());

            driver.nextDelivery().run();
            session.frame();
            var newLink = session.byRole(Role.BUTTON, "New document").orElseThrow();
            assertNotEquals(oldLink.id(), newLink.id());
            session.key(Key.TAB).key(Key.ENTER);
            assertEquals(List.of("#new"), driver.links);

            pane.set(new Contents(second, 300, 240));
            session.frame();
            afterUnmount = driver.nextDelivery();
            pane.set(new Contents(null, 300, 240));
            session.frame();
            driver.awaitRelease();
            assertFalse(newLink.isMounted());
            afterUnmount.run();
            assertEquals(2, driver.snapshots.size());
        }
    }

    @Test
    void activatesNativeHitsAndRejectsAClickFromThePreviousLayout() throws Exception {
        var driver = new Driver();
        var view = driver.view(resource("pointer.html"), resource("pointer.css"));
        var pane = Property.of(new Contents(view, 240, 210));

        try (var session = Offscreen.of(280, 235).session(new Column(new Pane(pane)))) {
            driver.nextDelivery().run();
            session.click(70, 108);
            driver.nextDelivery().run();
            session.click(113, 32);
            driver.nextDelivery().run();
            assertTrue(driver.links.isEmpty());

            session.click(130, 108);
            driver.nextDelivery().run();
            assertTrue(session.focused().orElseThrow().id().endsWith("-upper"));
            session.key(Key.ENTER);
            session.click(203, 46);
            driver.nextDelivery().run();
            var destinations = List.of("../notes?mode=all&page=2#files", "../notes?mode=all&page=2#files", "#visual");
            assertEquals(destinations, driver.links);

            session.click(30, 108);
            var previousHit = driver.nextDelivery();
            pane.set(new Contents(view, 220, 210));
            session.frame();
            previousHit.run();
            driver.nextDelivery().run();
            assertEquals(destinations, driver.links);
            assertEquals(220, driver.last().width());
        }
        driver.awaitRelease();
    }

    private static int fragments(Snapshot snapshot, String id) {
        return snapshot.nodes().stream()
                .filter(node -> node.id().equals(id))
                .findFirst()
                .orElseThrow()
                .regions()
                .size();
    }

    private static final class Driver {

        private final LinkedBlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        private final List<Snapshot> snapshots = new ArrayList<>();
        private final List<String> links = new ArrayList<>();
        private final AtomicReference<CompletionStage<@Nullable Void>> released = new AtomicReference<>();

        RetainedPane view(String html, String css) {
            return RetainedPane.of(LitehtmlProbe.library(), html, css)
                    .dispatchOn(ui::add)
                    .onSnapshot(snapshots::add)
                    .onFailure(problem -> fail("layout failed", problem))
                    .onLink(links::add)
                    .onMount(released::set);
        }

        Runnable nextDelivery() throws InterruptedException {
            var delivery = ui.poll(5, TimeUnit.SECONDS);
            assertNotNull(delivery, "the worker did not deliver a layout");
            return delivery;
        }

        void awaitRelease() throws Exception {
            assertNull(released.get().toCompletableFuture().get(5, TimeUnit.SECONDS));
        }

        Snapshot last() {
            return snapshots.getLast();
        }
    }

    private record Pane(Property<Contents> contents) implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return contents;
        }

        @Override
        public Widget build(BuildContext context) {
            return contents.get();
        }
    }

    private record Contents(@Nullable Widget child, int width, int height) implements Widget.Leaf, Styled, Paints {

        @Override
        public List<Widget> children() {
            return child == null ? List.of() : List.of(child);
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            return Box.of()
                    .style(style)
                    .size(Length.points(width), Length.points(height))
                    .children(children.toArray(Box[]::new));
        }
    }
}
