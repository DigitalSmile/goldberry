package dev.goldberry.content.select;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;

@Timeout(30)
class MarkdownVirtualizedTest {

    @Test
    void capsTheInitialMountInAHeadinglessDocument() {
        var blocks = IntStream.range(0, 5_000)
                .mapToObj(index -> (Block) new Paragraph(List.of(new Text("Paragraph " + index))))
                .toList();
        var tree = new ElementTree(MarkdownView.of(new Document(blocks)).virtualized());

        var mounted = mountedProse(tree.root());
        assertTrue(mounted > 0 && mounted < 100, "mounted " + mounted + " paragraphs");
    }

    @Test
    void keyboardScrollsToTheLastBlocksAndBack() {
        RendererRequirement.enforce();
        var opened = new ArrayList<String>();
        var tasks = new ArrayList<Integer>();
        var view = MarkdownView.of(document())
                .onLink(opened::add)
                .onTask(tasks::add)
                .virtualized();

        try (var session = session(view)) {
            assertTrue(session.byRole(Role.BUTTON, "First link").isPresent());
            assertTrue(session.byRole(Role.BUTTON, "Last link").isEmpty());

            session.click(8, 12).key(Key.END).advance(Duration.ofMillis(500));
            assertTrue(session.byRole(Role.BUTTON, "First link").isEmpty());
            session.click(session.byRole(Role.BUTTON, "Last link").orElseThrow());
            assertEquals(List.of("/last"), opened);
            session.click(session.byRole(Role.CHECKBOX).getFirst());
            assertEquals(List.of(2), tasks);

            session.key(Key.HOME).advance(Duration.ofMillis(500));
            assertTrue(session.byRole(Role.BUTTON, "First link").isPresent());
            assertTrue(session.byRole(Role.BUTTON, "Last link").isEmpty());
        }
    }

    @Test
    void endReachesTheBottomOfAnUnmeasuredTallBlock() {
        RendererRequirement.enforce();
        var source = "# Beginning\n\n" + "Short paragraph.\n\n".repeat(150)
                + "> Quoted paragraph.\n>\n".repeat(120)
                + "> [Final link](/final)\n";
        var opened = new ArrayList<String>();
        var view = MarkdownView.of(source).onLink(opened::add).virtualized();

        try (var session = session(view)) {
            assertTrue(session.byRole(Role.BUTTON, "Final link").isEmpty());

            session.click(8, 12).key(Key.END).advance(Duration.ofMillis(500));
            session.click(session.byRole(Role.BUTTON, "Final link").orElseThrow());
            assertEquals(List.of("/final"), opened);
        }
    }

    @Test
    void replacesTheBoundDocumentWhileScrolled() {
        RendererRequirement.enforce();
        var source = Property.of(document());
        var opened = new ArrayList<String>();
        var view = MarkdownView.following(source).onLink(opened::add).virtualized();

        try (var session = session(view)) {
            session.click(8, 12).key(Key.END).advance(Duration.ofMillis(500));
            assertTrue(session.byRole(Role.BUTTON, "Last link").isPresent());

            source.set("# Replacement\n\n[New link](/new)");
            session.advance(Duration.ZERO);
            assertTrue(session.byRole(Role.BUTTON, "Last link").isEmpty());
            session.click(session.byRole(Role.BUTTON, "New link").orElseThrow());
            assertEquals(List.of("/new"), opened);
        }
    }

    @Test
    void tabReachesDistantControlsInOrderAndCanLeaveTheDocument() {
        RendererRequirement.enforce();
        var opened = new ArrayList<String>();
        var view = MarkdownView.of(document()).onLink(opened::add).virtualized();
        var after = new Button("After").id("after");

        try (var session = session(new Column(view, after))) {
            session.click(session.byRole(Role.BUTTON, "First link").orElseThrow());
            assertTrue(session.byRole(Role.BUTTON, "Last link").isEmpty());

            session.key(Key.TAB).advance(Duration.ofMillis(500)).key(Key.ENTER);
            assertEquals(List.of("/first", "/last"), opened);
            session.key(Key.TAB);
            assertSame(session.byId("after").orElseThrow(), session.focused().orElseThrow());

            session.key("Shift+Tab")
                    .key("Shift+Tab")
                    .advance(Duration.ofMillis(500))
                    .key(Key.ENTER);
            assertEquals(List.of("/first", "/last", "/first"), opened);
        }
    }

    @Test
    void selectAllCopiesUnmountedBlocksAndSurvivesScrolling() {
        RendererRequirement.enforce();
        var view = MarkdownView.of(document()).virtualized();

        try (var session = session(view);
                var backend = new HeadlessBackend()) {
            assertTrue(session.byRole(Role.BUTTON, "Last link").isEmpty());
            session.click(8, 12).key("Ctrl+A");
            var selection = assertInstanceOf(
                            SelectableDocument.SelectionHost.class,
                            session.focused().orElseThrow().widget())
                    .state();
            var clipboard = backend.clipboard();
            assertTrue(selection.copyTo(clipboard));
            var copied = clipboard.text();
            assertTrue(copied.startsWith("First heading\nFirst link"), copied);
            assertTrue(copied.contains("Middle paragraph 250"));
            assertTrue(copied.contains("copy  spaces"));
            assertTrue(copied.contains("Last task"));
            assertTrue(copied.endsWith("Last heading\nLast link"));

            session.key(Key.END).advance(Duration.ofMillis(500));
            assertFalse(selection.washed().isEmpty());
            assertTrue(selection.copyTo(clipboard));
            assertEquals(copied, clipboard.text());
        }
    }

    private static Session session(Widget root) {
        return Offscreen.of(640, 320)
                .stylesheets(List.of(Controls.baseStylesheet(), Theme.NORD_LIGHT.load(), MarkdownStyles.stylesheet()))
                .session(root);
    }

    private static String document() {
        var source = new StringBuilder("""
                # First heading

                [First link](/first)

                - [ ] First task
                  - [ ] Nested task

                """);
        for (int index = 0; index < 500; index++) {
            source.append("Middle paragraph ").append(index).append("\n\n");
        }
        return source.append("""
                ```text
                copy  spaces
                ```

                - [ ] Last task

                # Last heading

                [Last link](/last)
                """).toString();
    }

    private static long mountedProse(Element root) {
        var paragraphs = root.classes().contains("md-prose") ? 1L : 0L;
        return paragraphs
                + root.children().stream()
                        .mapToLong(MarkdownVirtualizedTest::mountedProse)
                        .sum();
    }
}
