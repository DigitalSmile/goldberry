package dev.goldberry.content;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/// Supplies syntax colours for fenced Markdown and preformatted HTML code.
///
/// Install an implementation as a [java.util.ServiceLoader] provider. A named
/// module declares `provides dev.goldberry.content.CodeHighlighter with` its
/// provider class. On the class path, list the class in
/// `META-INF/services/dev.goldberry.content.CodeHighlighter`.
///
/// The views use the first provider that returns valid spans for the block.
/// With no matching provider, the block keeps its ordinary monospace style.
/// Providers are shared across views and run during a widget build. They must
/// be deterministic, thread-safe and return promptly without blocking.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
@FunctionalInterface
public interface CodeHighlighter {

    /// Marks ranges of the entire code block in source order. Spans must be
    /// disjoint, within the source and end at code point boundaries. Providers
    /// may mark a span across several lines.
    ///
    /// @param language the Markdown fence's first word or HTML's `language-` suffix
    /// @param source the block text, including line separators
    /// @return the marks to paint, or an empty list for the next provider to try
    List<Span> highlight(String language, String source);

    /// A half-open UTF-16 range and its CSS token kind.
    ///
    /// The view prefixes `kind` with `--gb-code-` to look up a CSS colour.
    /// The default styles colour `keyword`, `string`, `number`, and `comment`.
    /// Applications can style additional kinds in their own CSS.
    ///
    /// @param start the first marked UTF-16 code unit
    /// @param end one past the last marked UTF-16 code unit
    /// @param kind a lower-case name using letters, digits and hyphens
    record Span(int start, int end, String kind) {
        private static final Pattern KIND = Pattern.compile("[a-z][a-z0-9-]*");

        /// Requires a nonempty range and a lower-case token kind.
        public Span {
            Objects.requireNonNull(kind, "kind");
            if (start < 0 || end <= start || !KIND.matcher(kind).matches()) {
                throw new IllegalArgumentException("Invalid code span " + start + ".." + end + " (" + kind + ")");
            }
        }
    }
}
