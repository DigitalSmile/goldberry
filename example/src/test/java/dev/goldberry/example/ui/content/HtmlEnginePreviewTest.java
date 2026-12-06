package dev.goldberry.example.ui.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.example.ui.application.ChapterFixture;
import dev.goldberry.html.view.HtmlLayoutView;
import dev.goldberry.input.key.Key;
import dev.goldberry.widget.semantics.Role;
import dev.goldberry.widgets.text.Text;

class HtmlEnginePreviewTest {

    @Test
    void opensTheWidgetFallbackAndKeepsTheEditorWhenTheDialogCloses() {
        RendererRequirement.enforce();
        assumeFalse(HtmlLayoutView.isAvailable(), "the fallback test requires no HTML engine classifier");
        try (var fixture = new ChapterFixture();
                var session = fixture.window("html")) {
            var editor = session.byId("html-source").orElseThrow();
            session.click(HtmlEnginePreview.OPEN_ID).advance(Duration.ofMillis(250));
            assertTrue(session.byId(HtmlEnginePreview.FALLBACK_ID).isPresent());

            var tides = session.byRole(Role.BUTTON, "Tide window").orElseThrow();
            for (var tab = 0; tab < 4 && session.focused().orElse(null) != tides; tab++) {
                session.key(Key.TAB);
            }
            assertSame(tides, session.focused().orElseThrow());
            session.key(Key.ENTER);
            var status = (Text)
                    session.byId(HtmlEnginePreview.STATUS_ID).orElseThrow().widget();
            assertEquals("Tide window · Take the lower steps before 15:10.", status.resolved());

            session.key(Key.ESCAPE).advance(Duration.ofMillis(200));
            assertTrue(session.byId(HtmlEnginePreview.DIALOG_ID).isEmpty());
            assertSame(editor, session.byId("html-source").orElseThrow());
        }
    }
}
