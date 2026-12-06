package dev.goldberry.example.ui.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.RendererRequirement;
import dev.goldberry.example.ui.application.ChapterFixture;
import dev.goldberry.input.key.Key;
import dev.goldberry.markdown.model.Heading;
import dev.goldberry.markdown.view.MarkdownView;
import dev.goldberry.offscreen.Session;
import dev.goldberry.widget.Element;

@Timeout(30)
class LargeMarkdownCardTest {

    @Test
    void scrollsTheLargePreviewWithoutKeepingTheFirstHeadingMounted() {
        RendererRequirement.enforce();
        try (var fixture = new ChapterFixture();
                var session = fixture.window("markdown")) {
            var editor = session.byId("markdown-source").orElseThrow();

            session.click(LargeMarkdownCard.OPEN_ID).advance(Duration.ofMillis(250));
            assertTrue(session.byId(LargeMarkdownCard.DIALOG_ID).isPresent());
            assertTrue(session.byId(LargeMarkdownCard.DOCUMENT_ID + "-section").isEmpty());
            var headings = mountedHeadings(session);
            assertFalse(headings.isEmpty());
            assertTrue(headings.size() < 20, "Expected a bounded mount, got " + headings.size() + " headings");
            var initial = headings.getFirst();

            session.click(LargeMarkdownCard.DOCUMENT_ID).key(Key.END).advance(Duration.ofMillis(500));
            assertFalse(initial.isMounted());
            assertFalse(mountedHeadings(session).isEmpty());

            session.key(Key.ESCAPE).advance(Duration.ofMillis(200));
            assertTrue(session.byId(LargeMarkdownCard.DIALOG_ID).isEmpty());
            assertSame(editor, session.byId("markdown-source").orElseThrow());
        }
    }

    @Test
    void opensTheSectionPreviewAndKeepsTheEditor() {
        RendererRequirement.enforce();
        try (var fixture = new ChapterFixture();
                var session = fixture.window("markdown")) {
            var editor = session.byId("markdown-source").orElseThrow();
            assertTrue(session.byId(LargeMarkdownCard.DIALOG_ID).isEmpty());

            session.click(LargeMarkdownCard.SECTIONS_ID).advance(Duration.ofMillis(250));
            assertTrue(session.byId(LargeMarkdownCard.DIALOG_ID).isPresent());
            assertEquals("Maintenance window 1", mountedHeading(session));

            assertTrue(session.focus(LargeMarkdownCard.DOCUMENT_ID + "-section"));
            session.type("Maintenance window 240");
            assertEquals("Maintenance window 240", mountedHeading(session));

            session.key(Key.ESCAPE).advance(Duration.ofMillis(200));
            assertTrue(session.byId(LargeMarkdownCard.DIALOG_ID).isEmpty());
            assertSame(editor, session.byId("markdown-source").orElseThrow());
        }
    }

    private static List<Element> mountedHeadings(Session session) {
        return ChapterFixture.walk(session.byId(LargeMarkdownCard.DOCUMENT_ID).orElseThrow())
                .filter(element -> element.classes().contains("md-heading"))
                .toList();
    }

    private static String mountedHeading(Session session) {
        var root = session.byId(LargeMarkdownCard.DOCUMENT_ID).orElseThrow();
        var views = ChapterFixture.walk(root)
                .map(Element::widget)
                .filter(MarkdownView.class::isInstance)
                .map(MarkdownView.class::cast)
                .toList();
        assertEquals(1, views.size());
        return assertInstanceOf(
                        Heading.class, views.getFirst().resolved().blocks().getFirst())
                .text();
    }
}
