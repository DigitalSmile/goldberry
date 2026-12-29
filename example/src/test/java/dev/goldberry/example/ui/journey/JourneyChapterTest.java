package dev.goldberry.example.ui.journey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.css.select.Selector.PseudoClass;
import dev.goldberry.example.ShowcaseScene;
import dev.goldberry.input.key.Key;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.text.font.Fonts;
import dev.goldberry.widgets.form.textarea.TextArea;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.text.Text;

class JourneyChapterTest {
    private static final Duration TRANSITION = Duration.ofMillis(500);

    @ParameterizedTest
    @EnumSource(Theme.class)
    void companySettingsAndJournal(Theme theme) {
        RendererRequirement.enforce();
        try (var scene = new ShowcaseScene();
                var fonts = Fonts.bundled();
                var session = Offscreen.of(1200, 900)
                        .stylesheets(scene.stylesheets(theme))
                        .fonts(fonts)
                        .session(scene.root("journey"))) {
            assertTrue(session.overruns().isEmpty(), () -> session.overruns().toString());
            assertTrue(session.focus("company-filter"));
            session.type("shire");
            session.click("company-select");
            assertEquals("2 of 9 travellers · 2 selected", text(session, "company-status"));
            session.click("company-clear");
            assertEquals("9 of 9 travellers · 2 selected", text(session, "company-status"));

            session.click("journey-settings");
            assertFalse(session.focus("journey-share"));
            assertTrue(session.focus("journey-book"));
            session.type("Edited");
            assertEquals(
                    "The Red Book",
                    session.byId("journey-book")
                            .orElseThrow()
                            .findAncestor(TextInput.class)
                            .orElseThrow()
                            .resolved());
            session.click("journey-save");
            assertEquals("Current byline · Bilbo", text(session, "journey-byline"));
            assertTrue(session.byId("journey-author-field").orElseThrow().hasState(PseudoClass.INVALID));
            assertTrue(session.overruns().isEmpty(), () -> session.overruns().toString());
            assertTrue(session.focus("journey-name"));
            session.type("Frodo");
            assertFalse(session.byId("journey-author-field").orElseThrow().hasState(PseudoClass.INVALID));
            session.click("journey-save");
            session.click("journey-journal");
            assertEquals("Rivendell · by Frodo", text(session, "journal-author"));
            assertTrue(session.overruns().isEmpty(), () -> session.overruns().toString());

            assertTrue(session.focus("journal-entry"));
            session.type("Day one. ");
            assertEquals("Unsaved changes", text(session, "journal-status"));
            session.click("journal-review").advance(TRANSITION);
            session.key(Key.ENTER);
            session.advance(TRANSITION);
            assertTrue(session.overlays().isEmpty());
            assertEquals("Saved", text(session, "journal-status"));
            var saved = entry(session);
            assertTrue(saved.contains("Day one."));

            assertTrue(session.focus("journal-entry"));
            session.type("Day two. ");
            session.click("journal-review").advance(TRANSITION);
            session.key(Key.ESCAPE);
            session.advance(TRANSITION);
            assertTrue(entry(session).contains("Day two."));
            session.click("journal-review").advance(TRANSITION);
            session.click("journal-discard").advance(TRANSITION);
            assertTrue(session.overlays().isEmpty());
            assertEquals(saved, entry(session));
        }
    }

    private static String entry(Session session) {
        return session.byId("journal-entry")
                .orElseThrow()
                .findAncestor(TextArea.class)
                .orElseThrow()
                .resolved();
    }

    private static String text(Session session, String id) {
        return ((Text) session.byId(id).orElseThrow().widget()).resolved();
    }
}
