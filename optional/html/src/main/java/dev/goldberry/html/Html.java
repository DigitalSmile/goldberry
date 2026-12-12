package dev.goldberry.html;

import java.util.Objects;

import dev.goldberry.html.model.HtmlDocument;

/// Parses an HTML page or fragment into a document model.
///
/// ```java
/// var document = Html.parse(page.body());
///
/// var view = HtmlView.of(document);
/// var links = document.find("a");
/// var summary = document.text();
/// ```
///
/// The parser preserves fragments, ignores unmatched closing tags and closes
/// misnested elements innermost first. It keeps at most 128 elements open.
/// Opening another closes the innermost element and starts its sibling.
/// Void and self-closing tags need no slot. The model retains style rules,
/// link targets and image sources.
///
/// [dev.goldberry.html.view.HtmlView] renders the model as widgets and
/// scopes supported author styles to their own document. The application
/// provides navigation and resolves images.
///
/// Read more: [HTML view](https://goldberry.dev/docs/components/content.html#html-view).
public final class Html {

    private Html() {}

    /// Parses `html` into a document.
    ///
    /// @param html the source — a fragment or a whole page
    /// @return its nodes. [HtmlDocument#EMPTY] for empty text, never null
    public static HtmlDocument parse(String html) {
        Objects.requireNonNull(html, "html");
        if (html.isEmpty()) {
            return HtmlDocument.EMPTY;
        }
        return HtmlParser.parse(html);
    }
}
