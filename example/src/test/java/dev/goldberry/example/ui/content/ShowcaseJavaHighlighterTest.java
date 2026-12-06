package dev.goldberry.example.ui.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.content.CodeHighlighter.Span;

class ShowcaseJavaHighlighterTest {

    @Test
    void coloursWholeTokensInSourceOrder() {
        var highlighter = new ShowcaseJavaHighlighter();
        var source = "var newName = \"new //\"; 12 // return\n/* var */ true";

        var spans = highlighter.highlight("java", source);

        assertEquals(
                List.of(
                        new Span(0, 3, "keyword"),
                        new Span(14, 22, "string"),
                        new Span(24, 26, "number"),
                        new Span(27, 36, "comment"),
                        new Span(37, 46, "comment"),
                        new Span(47, 51, "keyword")),
                spans);
        assertTrue(highlighter.highlight("kdl", source).isEmpty());
    }
}
