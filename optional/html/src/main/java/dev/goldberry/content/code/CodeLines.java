package dev.goldberry.content.code;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.content.CodeHighlighter;
import dev.goldberry.content.CodeHighlighter.Span;
import dev.goldberry.content.inline.Words;
import dev.goldberry.widget.Widget;

/// Turns syntax marks into styled runs of selectable preformatted text.
public final class CodeLines {
    private CodeLines() {}

    private static final class Providers {
        private static final List<CodeHighlighter> ALL = ServiceLoader.load(CodeHighlighter.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
    }

    /// `lines` starts at the beginning of `source`, omitting its line separators.
    public static List<Widget> render(
            String source, List<String> lines, @Nullable String language, String lineClass, Words words) {
        var spans = language == null || language.isBlank() ? List.<Span>of() : spans(language, source);
        var widgets = new ArrayList<Widget>(lines.size());
        var classes = Set.of(lineClass);
        int start = 0;
        int first = 0;
        for (var line : lines) {
            int end = start + line.length();
            while (first < spans.size() && spans.get(first).end() <= start) {
                first++;
            }
            words.minter().block();
            // A space keeps a blank source line at the existing line height.
            var word = words.whole(line.isEmpty() ? " " : line, classes);
            widgets.add(
                    line.isEmpty() || first == spans.size() || spans.get(first).start() >= end
                            ? word
                            : new HighlightedLine(word, lineSpans(spans, first, start, end)));
            start = end + 1;
        }
        return widgets;
    }

    private static List<Span> lineSpans(List<Span> spans, int first, int start, int end) {
        var local = new ArrayList<Span>();
        for (int index = first; index < spans.size(); index++) {
            var span = spans.get(index);
            if (span.start() >= end) {
                break;
            }
            local.add(new Span(Math.max(start, span.start()) - start, Math.min(end, span.end()) - start, span.kind()));
        }
        return List.copyOf(local);
    }

    private static List<Span> spans(String language, String source) {
        for (var provider : Providers.ALL) {
            var spans = provider.highlight(language, source);
            if (!spans.isEmpty() && valid(spans, source)) {
                return List.copyOf(spans);
            }
        }
        return List.of();
    }

    static boolean valid(List<? extends @Nullable Span> spans, String source) {
        int end = 0;
        for (var span : spans) {
            if (span == null
                    || span.start() < end
                    || span.end() > source.length()
                    || splitsCodePoint(source, span.start())
                    || splitsCodePoint(source, span.end())) {
                return false;
            }
            end = span.end();
        }
        return true;
    }

    private static boolean splitsCodePoint(String source, int offset) {
        return offset > 0
                && offset < source.length()
                && Character.isSurrogatePair(source.charAt(offset - 1), source.charAt(offset));
    }
}
