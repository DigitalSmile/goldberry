package dev.goldberry.example.ui.gallery;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.Theme;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.value.CssLength;
import dev.goldberry.example.ShowcaseStyles;
import dev.goldberry.example.docs.CardShape;
import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.example.ui.gallery.cards.ShowcaseCard.Topic;
import dev.goldberry.example.ui.gallery.cards.Summaries;
import dev.goldberry.widget.ElementTree;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.text.Link;
import dev.goldberry.widgets.text.Text;

@DisplayName("a showcase card")
class ShowcaseCardTest {

    private static final DocLink BUTTON = DocLink.to("components/buttons", "button");

    private static final ShowcaseCard CARD =
            new ShowcaseCard("button-card", "Buttons", "A button runs an action when pressed.", BUTTON);

    @ParameterizedTest
    @EnumSource(Theme.class)
    @DisplayName("keeps a visible surface and edge without a resting shadow")
    void visibleAtRest(Theme theme) {
        var sheets = new ArrayList<>(Controls.stylesheets(theme));
        sheets.addAll(ShowcaseStyles.sheets());
        var resolver = new StyleResolver(sheets);
        var root = new ElementTree(new Column(CARD.of(new Button("Press"))).id("root")).root();
        var canvas = ComputedStyle.of(resolver.resolve(root), CssLength.Context.DEFAULT);
        var card = ComputedStyle.of(resolver.resolve(root.children().getFirst()), CssLength.Context.DEFAULT, canvas);

        assertEquals(255, card.background() >>> 24);
        assertNotEquals(canvas.background(), card.background());
        assertTrue(card.decoration().hasBorder());
        assertNotEquals(card.background(), card.decoration().border().top().argb());
        assertFalse(card.decoration().hasShadow());
    }

    @Test
    @DisplayName("is its head, its summary, then what it shows")
    void hasTheShape() {
        var demo = new Button("Press", () -> {});
        var card = CARD.of(demo);

        var head = assertInstanceOf(Row.class, card.children().getFirst());
        var docs = assertInstanceOf(Link.class, head.children().getLast());
        var summary = assertInstanceOf(Text.class, card.children().get(1));
        assertAll(
                () -> assertEquals("button-card", card.attributes().id()),
                () -> assertEquals(Set.of("wall-card"), card.attributes().classes()),
                () -> assertEquals(BUTTON.url(), docs.href()),
                () -> assertEquals(
                        "Read about Buttons in the guide", docs.attributes().name()),
                () -> assertEquals("A button runs an action when pressed.", summary.content()),
                () -> assertEquals(demo, card.children().getLast()),
                () -> assertEquals(List.of(), CardShape.problems(card)),
                () -> assertEquals(Optional.of(BUTTON), CardShape.link(card)));
    }

    @Test
    @DisplayName("with nothing to click is a reference card")
    void referenceHasNoContent() {
        var card = CARD.reference();

        assertAll(
                () -> assertEquals(2, card.children().size()),
                () -> assertTrue(card.attributes().classes().containsAll(Set.of("wall-card", "reference-card"))),
                () -> assertEquals(List.of(), CardShape.problems(card)));
    }

    @Test
    @DisplayName("shows related guide sections by name and keeps the main link")
    void linksRelatedTopics() {
        var focus = DocLink.to("guide/input", "focus");
        var actions = DocLink.to("applications", "actions");
        var card = CARD.topics(new Topic("Focus", focus), new Topic("Actions", actions))
                .reference();
        var topics = assertInstanceOf(Row.class, card.children().getLast());
        var first = assertInstanceOf(Link.class, topics.children().getFirst());
        assertAll(
                () -> assertEquals("Focus", first.label()),
                () -> assertEquals(focus.url(), first.href()),
                () -> assertEquals(
                        List.of(BUTTON, focus, actions), CardShape.links(card).toList()),
                () -> assertEquals(List.of(), CardShape.problems(card)));
    }

    @Test
    @DisplayName("keeps the classes it is given beside its own")
    void classedAddsClasses() {
        var card = CARD.classed("wide").of();

        assertEquals(Set.of("wall-card", "wide"), card.attributes().classes());
    }

    @Test
    @DisplayName("refuses a summary that cites a decision record")
    void refusesACitation() {
        var refused = assertThrows(
                IllegalArgumentException.class,
                () -> new ShowcaseCard("x", "X", "Explained in " + "A" + "DR-0107.", BUTTON));
        assertTrue(refused.getMessage().contains("decision record"), refused.getMessage());
    }

    @Test
    @DisplayName("refuses a summary longer than a glance")
    void refusesALongSummary() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShowcaseCard("x", "X", "word ".repeat(Summaries.LIMIT), BUTTON));
    }

    @Test
    @DisplayName("refuses a card with no summary")
    void refusesAnEmptySummary() {
        assertThrows(IllegalArgumentException.class, () -> new ShowcaseCard("x", "X", " ", BUTTON));
    }
}
