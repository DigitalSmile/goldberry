package dev.goldberry.content.code;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import dev.goldberry.content.CodeHighlighter.Span;

class CodeLinesTest {

    @Test
    void rejectsNullProviderSpan() {
        var spans = new ArrayList<@Nullable Span>();
        spans.add(new Span(0, 3, "keyword"));
        spans.add(null);
        assertFalse(CodeLines.valid(spans, "let x"));
    }
}
