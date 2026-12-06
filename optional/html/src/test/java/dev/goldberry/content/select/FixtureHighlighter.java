package dev.goldberry.content.select;

import java.util.ArrayList;
import java.util.List;

import dev.goldberry.content.CodeHighlighter;

/// A class-path provider for the document selection fixtures.
public final class FixtureHighlighter implements CodeHighlighter {

    @Override
    public List<Span> highlight(String language, String source) {
        if (language.equals("goldberry-invalid")) {
            return List.of(new Span(1, 2, "keyword"));
        }
        if (!language.equals("goldberry-fixture")) {
            return List.of();
        }
        var spans = new ArrayList<Span>();
        var keyword = source.indexOf("let");
        if (keyword >= 0) {
            spans.add(new Span(keyword, keyword + 3, "keyword"));
        }
        var comment = source.indexOf("/*");
        var end = source.indexOf("*/");
        if (comment >= 0 && end > comment) {
            spans.add(new Span(comment, end + 2, "comment"));
        }
        return spans;
    }
}
