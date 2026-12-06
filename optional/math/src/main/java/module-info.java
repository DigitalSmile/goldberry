/// Lays out TeX formulas using Goldberry's text and paint stack.
///
/// Read more: [Markdown view](https://goldberry.dev/docs/components/content.html#markdown-view).
module dev.goldberry.math {

    requires transitive dev.goldberry.widgets;
    requires transitive static org.jspecify;
    requires static dev.goldberry.html;

    exports dev.goldberry.math;
    exports dev.goldberry.math.view;

    uses dev.goldberry.widgets.markup.WidgetCatalog;

    provides dev.goldberry.content.FormulaRenderer with dev.goldberry.math.markdown.TexRenderer;
}
