package dev.goldberry.content;

/// Supplies a prepared document to an `html-view` or `markdown-view` with `src=`.
///
/// Register one under an application name before inflating the markup.
///
/// ```java
/// DocumentSource help = () -> "# Help";
/// ```
///
/// The view reads the source once per inflation on the inflater's thread. Load
/// file and network content before inflation. Use `bind=` for live updates.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
@FunctionalInterface
public interface DocumentSource {

    /// Returns the prepared text, which may be empty.
    String text();
}
