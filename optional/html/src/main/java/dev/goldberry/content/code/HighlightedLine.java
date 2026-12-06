package dev.goldberry.content.code;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import dev.goldberry.content.CodeHighlighter.Span;
import dev.goldberry.content.select.word.Word;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.input.handler.Located;
import dev.goldberry.paint.Box;
import dev.goldberry.render.model.LogicalRect;
import dev.goldberry.text.SpanPaint;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.style.Paints;
import dev.goldberry.widget.style.Styled;

/// Paint-only syntax marks over the same shaped line and selection entry.
record HighlightedLine(Word word, List<Span> spans) implements Widget.Leaf, Styled, Paints, Located {

    @Override
    public String cssType() {
        return word.cssType();
    }

    @Override
    public Set<String> classes() {
        return word.classes();
    }

    @Override
    public Object key() {
        return word.key();
    }

    @Override
    public void located(LogicalRect self, LogicalRect clip) {
        word.located(self, clip);
    }

    @Override
    public Box render(ComputedStyle style, List<Box> children, Context context) {
        var box = word.render(style, children, context);
        var text = Objects.requireNonNull(box.text());
        var paints = new ArrayList<SpanPaint>(spans.size());
        for (var span : spans) {
            var ink = context.color("--gb-code-" + span.kind(), text.argb());
            if (ink != text.argb()) {
                paints.add(new SpanPaint(
                        span.start(),
                        span.end(),
                        ink,
                        text.flow().decorations(),
                        0,
                        text.flow().decorationPaint()));
            }
        }
        return paints.isEmpty()
                ? box
                : box.text(new Box.Text(
                        text.paragraph(), text.argb(), text.flow(), paints, text.shadows(), text.ranges()));
    }
}
