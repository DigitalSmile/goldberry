package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlInteractionProbeTest.captureSnapshots;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.html.litehtml.LitehtmlInteractionProbeTest.Region;
import dev.goldberry.html.litehtml.LitehtmlInteractionProbeTest.Semantic;
import dev.goldberry.html.litehtml.LitehtmlInteractionProbeTest.Snapshot;
import dev.goldberry.input.event.KeyEvent;
import dev.goldberry.input.handler.Handles;
import dev.goldberry.input.key.Key;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.layout.Position;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.paint.Box;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;

class LitehtmlKeyboardProbeTest {

    @Test
    void keyboardProjectionKeepsFocusAndDocumentOrderAfterResize() throws Throwable {
        var frames = captureSnapshots();
        var wide = frames.getFirst();
        var narrow = frames.getLast();
        var layout = Property.of(wide);
        var activated = new ArrayList<String>();

        try (var session = Offscreen.of(wide.width(), narrow.height()).session(new Document(layout, activated::add))) {
            assertSemantics(session);
            var playbook = session.byId("playbook").orElseThrow();
            var notes = session.byId("notes").orElseThrow();
            assertRegion(session, playbook, linkBounds(wide, "playbook"));

            session.key(Key.TAB);
            assertSame(playbook, session.focused().orElseThrow());
            session.key(Key.ENTER).key(Key.TAB);
            assertSame(notes, session.focused().orElseThrow());
            session.key("Shift+Tab");
            assertSame(playbook, session.focused().orElseThrow());

            layout.set(narrow);
            session.frame();
            assertSame(playbook, session.focused().orElseThrow());
            assertSemantics(session);
            assertRegion(session, playbook, linkBounds(narrow, "playbook"));
            session.key(Key.ENTER).key(Key.TAB);
            assertSame(notes, session.focused().orElseThrow());
            session.key(Key.ENTER).key("Shift+Tab");
            assertSame(playbook, session.focused().orElseThrow());
            assertEquals(List.of("../ops/readiness", "../ops/readiness", "#handoff"), activated);
        }
    }

    private static void assertSemantics(Session session) {
        var main = session.byRole(Role.GROUP, "Incident guide").orElseThrow();
        assertEquals("guide", main.id());
        assertEquals(
                List.of("title", "playbook", "notes", "handoff"),
                main.children().stream().map(Element::id).toList());
        assertEquals(
                List.of("title", "handoff"),
                session.byRole(Role.TEXT).stream().map(Element::id).toList());
        assertEquals(
                "title",
                session.byRole(Role.TEXT, "Incident handoff").orElseThrow().id());
        assertEquals(
                "handoff",
                session.byRole(Role.TEXT, "What to hand off").orElseThrow().id());
        assertEquals(
                List.of("playbook", "notes"),
                session.byRole(Role.BUTTON).stream().map(Element::id).toList());
        assertEquals(
                "playbook",
                session.byRole(Role.BUTTON, "Open the regional readiness playbook")
                        .orElseThrow()
                        .id());
        assertEquals(
                "notes",
                session.byRole(Role.BUTTON, "Handoff notes").orElseThrow().id());
        assertTrue(session.byId("hidden").isEmpty());
    }

    private static void assertRegion(Session session, Element link, LogicalRect bounds) {
        var region = session.regions().stream()
                .filter(candidate -> candidate.owner() == link)
                .findFirst()
                .orElseThrow();
        assertEquals(bounds.left(), region.left(), 1);
        assertEquals(bounds.top(), region.top(), 1);
        assertEquals(bounds.width(), region.width(), 1);
        assertEquals(bounds.height(), region.height(), 1);
    }

    private static LogicalRect linkBounds(Snapshot snapshot, String id) {
        var fragments = snapshot.regions().stream()
                .filter(region -> id.equals(region.id()))
                .toList();
        var left = fragments.stream().mapToDouble(Region::x).min().orElseThrow();
        var top = fragments.stream().mapToDouble(Region::y).min().orElseThrow();
        var right = fragments.stream().mapToDouble(Region::right).max().orElseThrow();
        var bottom = fragments.stream().mapToDouble(Region::bottom).max().orElseThrow();
        return LogicalRect.of((float) left, (float) top, (float) (right - left), (float) (bottom - top));
    }

    private record Document(Observable<Snapshot> layout, Consumer<String> activate) implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return layout;
        }

        @Override
        public Widget build(BuildContext context) {
            var current = layout.get();
            var main = current.semantics().getFirst();
            var children = current.semantics().stream()
                    .filter(node -> main.id().equals(node.parent()))
                    .<Widget>map(node -> project(current, node))
                    .toList();
            return new SemanticBox(
                    main, Role.GROUP, LogicalRect.of(0, 0, current.width(), current.height()), children, null);
        }

        private SemanticBox project(Snapshot current, Semantic node) {
            if (node.role().equals("link")) {
                var href = current.destinations().get(node.id());
                return new SemanticBox(
                        node, Role.BUTTON, linkBounds(current, node.id()), List.of(), () -> activate.accept(href));
            }
            return new SemanticBox(node, Role.TEXT, LogicalRect.of(0, 0, 0, 0), List.of(), null);
        }
    }

    private record SemanticBox(
            Semantic semantic,
            Role role,
            LogicalRect bounds,
            List<Widget> children,
            @Nullable Runnable activate) implements Widget.Leaf, Styled, Paints, Semantics, Handles {

        @Override
        public String id() {
            return semantic.id();
        }

        @Override
        public Object key() {
            return semantic.id();
        }

        @Override
        public String accessibleName() {
            return semantic.name();
        }

        @Override
        public boolean isFocusable() {
            return activate != null;
        }

        @Override
        public void onKey(KeyEvent event) {
            if (activate != null && event.kind() == KeyEvent.Kind.PRESSED && event.key() == Key.ENTER) {
                activate.run();
                event.consume();
            }
        }

        @Override
        public Box render(ComputedStyle style, List<Box> children, Context context) {
            var box = Box.of()
                    .style(style)
                    .size(Length.points(bounds.width()), Length.points(bounds.height()))
                    .children(children.toArray(Box[]::new));
            if (activate == null) {
                return box;
            }
            return box.position(Position.ABSOLUTE)
                    .inset(new Insets(
                            Length.points(bounds.top()),
                            Length.UNDEFINED,
                            Length.UNDEFINED,
                            Length.points(bounds.left())));
        }
    }
}
