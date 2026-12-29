package dev.goldberry.example.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Theme;
import dev.goldberry.example.ShowcaseScene;
import dev.goldberry.example.ui.Screen;
import dev.goldberry.example.ui.shell.navigation.JumpBar;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.offscreen.Session;
import dev.goldberry.text.font.Fonts;
import dev.goldberry.widgets.Scrollbars;

/// The jump bar and the ring it draws, in the window the showcase builds.
@DisplayName("jumping to a card")
class CardSpotlightTest {

    private ShowcaseScene scene;
    private Fonts fonts;
    private Session session;

    @BeforeEach
    void open() {
        RendererRequirement.enforce();
        scene = new ShowcaseScene();
        fonts = Fonts.bundled();
        session = Offscreen.of(1920, 976)
                .stylesheets(scene.stylesheets(Theme.NORD_DARK))
                .fonts(fonts)
                .session(scene.root("design"));
    }

    @AfterEach
    void close() {
        if (session != null) {
            session.close();
        }
        if (fonts != null) {
            fonts.close();
        }
        if (scene != null) {
            scene.close();
        }
    }

    private boolean ringed() {
        return session.overlays().stream().anyMatch(overlay -> overlay.widget() instanceof Spotlight);
    }

    private void jumpTo(String id) {
        if (session.byId(JumpBar.ID).isEmpty()) {
            session.click("page-sections");
        }
        session.click(JumpBar.chipId(id)).advance(Duration.ofMillis(600));
        var card = session.host().anchor(id).orElseThrow().painted();
        assertEquals(new Spotlight(card), session.overlays().getLast().widget());
    }

    @Test
    void sectionsAreOptional() {
        assertTrue(session.byId(JumpBar.ID).isEmpty());
        session.click("page-sections");
        assertTrue(session.byId(JumpBar.ID).isPresent());
        session.click("page-sections");
        assertTrue(session.byId(JumpBar.ID).isEmpty());
    }

    @Test
    @DisplayName("a chip scrolls its card to the top of the screen and rings it for a moment")
    void aChipJumps() {
        var card = "design-accessibility";
        var page = session.host().anchor(Screen.PAGE).orElseThrow().painted();
        var before = session.host().anchor(card).orElseThrow().painted().top();
        assertTrue(before > page.top() + page.size().height(), "the card starts below the fold");

        jumpTo(card);

        // The page ends before this card can reach the top.
        var after = session.host().anchor(card).orElseThrow().painted().top();
        assertTrue(after < before, () -> "the page did not move: " + before + " then " + after);
        assertTrue(
                after >= page.top() && after < page.top() + page.size().height(),
                () -> "the card is at " + after + ", outside a page at " + page);

        session.advance(Duration.ofMillis(1600));
        assertFalse(ringed(), "and the ring goes again");
    }

    @Test
    @DisplayName("one click reaches the next chip and the controls inside the highlighted card")
    void clicksThroughSpotlight() {
        jumpTo("design-accessibility");
        jumpTo("design-scrollbars");
        session.click("design-scrollbars-switch");
        assertEquals(Scrollbars.ALWAYS, scene.model().appearance().scrollbars());
        jumpTo("design-keyboard");
    }

    @Test
    @DisplayName("a card the screen did not build is not found, and nothing is drawn")
    void aMissingCard() {
        var spotlight = new CardSpotlight();

        assertFalse(spotlight.show(session.host(), "no-such-card"));
        session.advance(Duration.ofMillis(600));
        assertFalse(ringed());
    }
}
