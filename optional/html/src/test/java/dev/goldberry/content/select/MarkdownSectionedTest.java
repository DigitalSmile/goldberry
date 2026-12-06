package dev.goldberry.content.select;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Property;
import dev.goldberry.css.Theme;
import dev.goldberry.input.key.Key;
import dev.goldberry.markdown.model.Block;
import dev.goldberry.markdown.model.Document;
import dev.goldberry.markdown.model.Paragraph;
import dev.goldberry.markdown.model.Text;
import dev.goldberry.markdown.view.MarkdownStyles;
import dev.goldberry.markdown.view.MarkdownView;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.render.backend.headless.HeadlessBackend;
import dev.goldberry.widget.Element;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widget.semantics.Semantics;
import dev.goldberry.widgets.Controls;

@Timeout(30)
class MarkdownSectionedTest {

    @Test
    void capsMountedBlocksInAHeadinglessDocument() {
        var blocks = IntStream.range(0, 5_000)
                .mapToObj(index -> (Block) new Paragraph(List.of(new Text("Paragraph " + index))))
                .toList();
        var tree = new ElementTree(MarkdownView.of(new Document(blocks)).sectioned());

        assertEquals(24, mountedProse(tree.root()));
    }

    @Test
    void keyboardCanReachASectionAndCopyFollowLinksAndToggleTasks() {
        RendererRequirement.enforce();
        var source = new StringBuilder("""
                # First

                - [ ] Original task
                  - [ ] Nested task

                [guide]: /original-location

                """);
        for (int chapter = 0; chapter < 100; chapter++) {
            source.append("## Chapter ").append(chapter).append("\n\nBody before the target.\n\n");
        }
        source.append("""
                # Target

                [Open reference][guide]

                - [ ] Last task
                """);
        var opened = new ArrayList<String>();
        var tasks = new ArrayList<Integer>();
        var view = MarkdownView.of(source.toString())
                .id("preview")
                .onLink(opened::add)
                .onTask(tasks::add)
                .sectioned();

        try (var session = session(view);
                var backend = new HeadlessBackend()) {
            assertTrue(session.byRole(Role.BUTTON, "Open reference").isEmpty());
            assertTrue(session.focus("preview-section"));
            session.type("Target");
            assertEquals(1, session.byRole(Role.CHECKBOX).size());
            assertTrue(session.byRole(Role.BUTTON, "Open reference").isPresent());

            session.key(Key.TAB).key("Ctrl+A");
            var selection = assertInstanceOf(
                    SelectableDocument.SelectionHost.class,
                    session.focused().orElseThrow().widget());
            var clipboard = backend.clipboard();
            assertTrue(selection.state().copyTo(clipboard));
            var copied = clipboard.text();
            assertTrue(copied.contains("Target\nOpen reference"), copied);
            assertTrue(copied.contains("Last task"));
            assertFalse(copied.contains("Original task"));

            session.key(Key.TAB).key(Key.ENTER);
            assertEquals(List.of("/original-location"), opened);
            session.key(Key.TAB).key(Key.SPACE);
            assertEquals(List.of(2), tasks);
        }
    }

    @Test
    void canPageWithoutOpeningTheChooserAndKeepsAHeadingWhenEarlierContentChanges() {
        RendererRequirement.enforce();
        var source = Property.of("# One\n\nFirst body\n\n# Two\n\nSecond body");
        var view = MarkdownView.following(source).id("preview").sectioned();

        try (var session = session(view)) {
            session.click(session.byRole(Role.BUTTON, "Next").orElseThrow());
            assertEquals("Two", selectedSection(session));
            source.set("# Inserted\n\nNew body\n\n" + source.get());
            session.advance(Duration.ZERO);
            assertEquals("Two", selectedSection(session));
            session.click(session.byRole(Role.BUTTON, "Previous").orElseThrow());
            assertEquals("One", selectedSection(session));
        }
    }

    private static Session session(Widget root) {
        return Offscreen.of(640, 320)
                .stylesheets(List.of(Controls.baseStylesheet(), Theme.NORD_LIGHT.load(), MarkdownStyles.stylesheet()))
                .session(root);
    }

    private static String selectedSection(Session session) {
        var chooser = session.byId("preview-section").orElseThrow();
        return assertInstanceOf(Semantics.class, chooser.widget()).accessibleName();
    }

    private static long mountedProse(Element root) {
        var paragraphs = root.classes().contains("md-prose") ? 1L : 0L;
        return paragraphs
                + root.children().stream()
                        .mapToLong(MarkdownSectionedTest::mountedProse)
                        .sum();
    }
}
