package dev.goldberry.example.ui.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import dev.goldberry.content.CodeHighlighter;

/// Supplies token colours for the Java examples in the HTML and Markdown screens.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
public final class ShowcaseJavaHighlighter implements CodeHighlighter {

    private static final Set<String> KEYWORDS = Set.of("class", "false", "new", "return", "true", "var", "void");

    // shortcut: the demonstration covers common tokens, use a lexer when it needs full Java syntax.
    private static final Pattern TOKENS = Pattern.compile("""
            //[^\\r\\n]*+ | /\\*(?s:.*?)(?:\\*/|\\z)
            | "(?:[^"\\\\\\r\\n]++|\\\\[^\\r\\n])*+(?:"|(?=\\r|\\n|\\z))
            | [0-9][0-9_]*+
            | \\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+
            """, Pattern.COMMENTS);

    @Override
    public List<Span> highlight(String language, String source) {
        if (!"java".equals(language)) {
            return List.of();
        }
        var matches = TOKENS.matcher(source);
        var spans = new ArrayList<Span>();
        while (matches.find()) {
            var token = matches.group();
            var kind = switch (token.charAt(0)) {
                case '/' -> "comment";
                case '"' -> "string";
                case '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> "number";
                default -> KEYWORDS.contains(token) ? "keyword" : "";
            };
            if (!kind.isEmpty()) {
                spans.add(new Span(matches.start(), matches.end(), kind));
            }
        }
        return List.copyOf(spans);
    }
}
