package dev.goldberry.markdown.model;

import java.util.List;
import java.util.Objects;

/// TeX from a `$…$` inline span or a `$$…$$` display span.
///
/// @param tex source inside the delimiters
/// @param display whether the span uses double delimiters
public record Formula(String tex, boolean display) implements Inline {
    public Formula {
        Objects.requireNonNull(tex, "tex");
    }

    @Override
    public List<Inline> children() {
        return List.of();
    }

    /// The TeX with its Markdown delimiters, for copying or plain-text output.
    public String delimited() {
        var delimiter = display ? "$$" : "$";
        return delimiter + tex + delimiter;
    }
}
