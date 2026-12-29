package dev.goldberry.widgets.form.parts;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.BoxEdges;
import dev.goldberry.text.font.Font;

/// Size a single-line control after the renderer has applied the user's text scale.
public final class ControlLine {
    private ControlLine() {}

    /// A tight CSS line must still leave room for the font's natural line.
    public static double height(Font font) {
        return Math.max(font.lineHeight(), font.naturalLineHeight());
    }

    /// Keep the density's base height unless the line and its insets need more room.
    public static Box box(ComputedStyle style, Font font) {
        var box = Box.of().style(style);
        if (box.height() instanceof Length.Points(var height)) {
            var needed = Math.ceil(height(font) + BoxEdges.content(box, 0, 0).vertical());
            if (height < needed) {
                return box.size(box.width(), Length.points((float) needed));
            }
        }
        return box;
    }
}
