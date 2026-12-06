package dev.goldberry.content;

import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;

/// Supplies inline TeX rendering to the Markdown view through [java.util.ServiceLoader].
/// The view selects the first provider. Without a provider, it shows the source.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
@FunctionalInterface
public interface FormulaRenderer {
    /// A widget that supplies a single object-replacement character through
    /// [dev.goldberry.text.Paragraph#inline] during rendering.
    Widget formula(String tex, Attributes attributes);
}
