package dev.goldberry.html.litehtml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.cascade.CascadeLayer;
import dev.goldberry.html.litehtml.RetainedDocument.Node;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.image.Image;
import dev.goldberry.input.key.Key;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.render.model.LogicalPoint;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;

class DocumentViewTest {

    @Test
    void paintsWhenSemanticMetadataIsEmptyAndPresentsRootLinks() {
        RendererRequirement.enforce();
        var frames = Property.of(snapshot());
        var activated = new ArrayList<String>();
        var view = new Projection(frames, _ -> {}, node -> activated.add(node.destination()));

        try (var session = Offscreen.of(120, 80).session(view)) {
            assertEquals(0xff438162, session.frame().argb(5, 5));
            assertTrue(session.byRole(Role.BUTTON).isEmpty());

            frames.set(snapshot(link("home", "", "Home", LogicalRect.of(10, 10, 12, 12))));
            session.frame();
            assertEquals(
                    "home", session.byRole(Role.BUTTON, "Home").orElseThrow().id());
            session.key(Key.TAB).key(Key.ENTER);
            assertEquals(List.of("#home"), activated);
        }
    }

    @Test
    void projectsNestedGroupsAndKeepsLinkFocusAndFragmentsAcrossLayouts() {
        RendererRequirement.enforce();
        var first = LogicalRect.of(10, 28, 20, 10);
        var second = LogicalRect.of(45, 50, 25, 10);
        var landmark = new Node("main", "", "main", 0, "Article", "", List.of());
        var group = new Node("section", "main", "group", 0, "References", "", List.of());
        var heading = new Node("title", "section", "heading", 2, "Read more", "", List.of());
        var navigation = new Node("nav", "", "group", 0, "Navigation", "", List.of());
        var index = link("index", "nav", "Index", LogicalRect.of(80, 55, 20, 10));
        var frames = Property.of(
                snapshot(landmark, group, heading, link("notes", "title", "Notes", first), navigation, index));
        var activated = new ArrayList<String>();
        var clicks = new ArrayList<LogicalPoint>();
        var view = new Projection(frames, clicks::add, node -> activated.add(node.destination()));
        var focus = Stylesheet.parse(
                CascadeLayer.APPLICATION, "litehtml-link:focus-visible { outline: 2px solid #1642b0; }");

        try (var session = Offscreen.of(120, 80).stylesheets(List.of(focus)).session(view)) {
            assertEquals(
                    List.of("main", "section", "nav"),
                    session.byRole(Role.GROUP).stream().map(Element::id).toList());
            assertEquals(
                    "section",
                    session.byRole(Role.GROUP, "References").orElseThrow().id());
            var title = session.byRole(Role.TEXT, "Read more").orElseThrow();
            var notes = session.byRole(Role.BUTTON, "Notes").orElseThrow();
            assertSame(notes, title.children().getFirst());
            assertEquals(
                    List.of("notes", "index"),
                    session.byRole(Role.BUTTON).stream().map(Element::id).toList());
            session.key(Key.TAB);
            assertSame(notes, session.focused().orElseThrow());

            frames.set(snapshot(
                    landmark, group, heading, link("notes", "title", "Notes", first, second), navigation, index));
            var image = session.frame();
            assertSame(notes, session.focused().orElseThrow());
            assertEquals(0xff1642b0, image.argb(18, 29));
            assertEquals(0xff1642b0, image.argb(55, 51));

            session.key(Key.ENTER).key(Key.TAB).key(Key.ENTER);
            session.click(12, 30).click(50, 52).click(35, 44);
            assertEquals(List.of("#notes", "#index"), activated);
            assertEquals(List.of(new LogicalPoint(12, 30), new LogicalPoint(50, 52), new LogicalPoint(35, 44)), clicks);
        }
    }

    private static Snapshot snapshot(Node... nodes) {
        var pixels = new int[120 * 80];
        pixels[5 * 120 + 5] = 0xff438162;
        return new Snapshot(Image.ofArgb(120, 80, pixels), List.of(nodes), 120, 80);
    }

    private static Node link(String id, String parent, String name, LogicalRect... fragments) {
        return new Node(id, parent, "link", 0, name, "#" + id, List.of(fragments));
    }

    private record Projection(Property<Snapshot> frames, Consumer<LogicalPoint> pointer, Consumer<Node> activate)
            implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return frames;
        }

        @Override
        public Widget build(BuildContext context) {
            return new DocumentView(frames.get(), _ -> {}, pointer, activate);
        }
    }
}
