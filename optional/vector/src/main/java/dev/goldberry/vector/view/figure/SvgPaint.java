package dev.goldberry.vector.view.figure;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.icon.Icon;
import dev.goldberry.image.Image;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Painter;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.image.Fit;
import dev.goldberry.widgets.core.image.IntrinsicSize;

/// What [SvgBox] and [SvgFigure] share: how big the box is, and the document
/// drawn in it in the box's `color`.
final class SvgPaint {

    private SvgPaint() {}

    /// The document's classes, and `loading` or `error` while the load stands
    /// there.
    static Set<String> classes(SvgLoad load, Attributes attributes) {
        var word = switch (load) {
            case SvgLoad.Loading() -> "loading";
            case SvgLoad.Failed(var _) -> "error";
            case SvgLoad.Ready(var _) -> null;
        };
        if (word == null) {
            return attributes.classes();
        }
        var classes = new HashSet<>(attributes.classes());
        classes.add(word);
        return Set.copyOf(classes);
    }

    /// What a failed view shows inside itself: the icon, and the alt text when
    /// there is some.
    static List<Widget> failureParts(SvgLoad load, String alt, @Nullable Icon icon) {
        if (!(load instanceof SvgLoad.Failed)) {
            return List.of();
        }
        var parts = new ArrayList<Widget>(2);
        if (icon != null) {
            parts.add(new SvgErrorIcon(icon));
        }
        if (!alt.isBlank()) {
            parts.add(new SvgAlt(alt));
        }
        return List.copyOf(parts);
    }

    static Box render(SvgLoad load, Fit fit, double measuredWidth, ComputedStyle style, List<Box> children) {
        var box = Box.of().style(style).children(children.toArray(Box[]::new));
        if (!(load instanceof SvgLoad.Ready(var document))) {
            return box;
        }
        var natural = document.naturalSize();
        var size = IntrinsicSize.of(natural.width(), natural.height(), measuredWidth, style);
        if (size != null) {
            box = box.size(size[0], size[1]);
        }
        Image drawing;
        try {
            drawing = document.in(style.color());
        } catch (RuntimeException e) {
            // The document parsed in black when it was read; another colour
            // cannot make it unreadable, but a library released since can.
            return box;
        }
        return box.painting(new SvgPainter(drawing, fit, natural.width(), natural.height()));
    }

    /// The drawing as a value: the same document in the same colour, placed the
    /// same way, is an equal painter, and a new colour is a new drawing.
    ///
    /// The frame draws it from a raster of the device pixels it covers.
    private record SvgPainter(Image drawing, Fit fit, double naturalWidth, double naturalHeight) implements Painter {

        @Override
        public void paint(Frame frame, LogicalSize area) {
            var placement = fit.place(
                    drawing.width(), drawing.height(), naturalWidth, naturalHeight, area.width(), area.height());
            if (placement != null) {
                frame.drawImage(
                        drawing,
                        placement.source(),
                        placement.x(),
                        placement.y(),
                        placement.width(),
                        placement.height(),
                        1);
            }
        }
    }
}
