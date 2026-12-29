package dev.goldberry.widgets.form.parts;

import dev.goldberry.layout.Align;
import dev.goldberry.layout.Insets;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.text.font.Font;

/// The single line shared by a text input and a closed select.
public final class FieldLine {

    private FieldLine() {}

    /// Align the first lines. An empty value still reserves its body baseline.
    public static Box align(Box label, Box control, Font body) {
        var pad = label.padding();
        if (label.text() == null || !pad.top().equals(Insets.ZERO.top())) {
            return label;
        }
        // Date and time pickers wrap the editor in an auto-height row.
        if (!(control.height() instanceof Length.Points) && !control.children().isEmpty()) {
            control = control.children().getFirst();
        }
        if (control.alignItems() != Align.CENTER || !(control.height() instanceof Length.Points(var height))) {
            return label;
        }
        var parts = control.children();
        if (parts.size() == 1 && parts.getFirst().text() == null) {
            // Percentage-padded editors place their value inside an in-flow content box.
            parts = parts.getFirst().children();
        }
        for (var part : parts) {
            if (part.text() != null) {
                body = part.text().paragraph().font();
                break;
            }
        }
        var top = (height - body.lineHeight()) / 2
                + body.ascent()
                - label.text().paragraph().font().ascent();
        return label.padding(
                new Insets(Length.points((float) Math.max(0, top)), pad.right(), pad.bottom(), pad.left()));
    }
}
