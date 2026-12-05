package dev.goldberry.widgets.core.image.render;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleConsumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.css.ComputedStyle;
import dev.goldberry.icon.Icon;
import dev.goldberry.image.Image;
import dev.goldberry.layout.Length;
import dev.goldberry.paint.Box;
import dev.goldberry.paint.Frame;
import dev.goldberry.paint.Painter;
import dev.goldberry.render.model.LogicalSize;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.image.Fit;
import dev.goldberry.widgets.core.image.IntrinsicSize;

/// What [ImageBox] and [ImageFigure] share: how big the box is, and what is drawn
/// in it.
///
/// ## The size is the image's until a stylesheet says otherwise
///
/// The arithmetic is [IntrinsicSize]'s, which other widgets that show a picture
/// size themselves by too.
public final class ImagePaint {

    private ImagePaint() {}

    /// The name of the icon a failed load shows.
    static final String ERROR_ICON = "image-off";

    /// Its size, in logical pixels.
    static final double ERROR_ICON_SIZE = 20;

    /// The document's classes, and `loading` or `error` while the load stands
    /// there.
    static Set<String> classes(ImageLoad load, Attributes attributes) {
        var word = switch (load) {
            case ImageLoad.Loading() -> "loading";
            case ImageLoad.Failed(var _) -> "error";
            case ImageLoad.Ready(var _, var _) -> null;
        };
        if (word == null) {
            return attributes.classes();
        }
        var classes = new HashSet<>(attributes.classes());
        classes.add(word);
        return Set.copyOf(classes);
    }

    /// What a failed image shows inside itself: the icon, and the alt text when
    /// there is some.
    static List<Widget> failureParts(ImageLoad load, String alt, @Nullable Icon icon) {
        if (!(load instanceof ImageLoad.Failed)) {
            return List.of();
        }
        var parts = new ArrayList<Widget>(2);
        if (icon != null) {
            parts.add(new ImageErrorIcon(icon));
        }
        if (!alt.isBlank()) {
            parts.add(new ImageAlt(alt));
        }
        return List.copyOf(parts);
    }

    static Box render(ImageLoad load, Fit fit, double measuredWidth, ComputedStyle style, List<Box> children) {
        var box = Box.of().style(style).children(children.toArray(Box[]::new));
        if (!(load instanceof ImageLoad.Ready ready)) {
            return box;
        }
        var naturalWidth = ready.naturalWidth();
        var naturalHeight = ready.naturalHeight();
        var width = style.width();
        var height = style.height();
        var size = intrinsic(width, height, naturalWidth, naturalHeight, measuredWidth, style);
        if (size != null) {
            box = box.size(size[0], size[1]);
        }
        return box.painting(new ImagePainter(ready.image(), fit, naturalWidth, naturalHeight));
    }

    /// The picture as a value. An [Image] is immutable and compared by
    /// identity, so the same loaded image placed the same way is an equal
    /// painter, and an animation's next frame, which is a new image, is not.
    private record ImagePainter(Image image, Fit fit, double naturalWidth, double naturalHeight) implements Painter {

        @Override
        public void paint(Frame frame, LogicalSize area) {
            var placement =
                    fit.place(image.width(), image.height(), naturalWidth, naturalHeight, area.width(), area.height());
            if (placement != null) {
                frame.drawImage(
                        image,
                        placement.source(),
                        placement.x(),
                        placement.y(),
                        placement.width(),
                        placement.height(),
                        1);
            }
        }
    }

    /// The width and height the box should take, or null to leave the
    /// stylesheet's: [IntrinsicSize#of(Length, Length, double, double, double,
    /// ComputedStyle)].
    public static Length @Nullable [] intrinsic(
            Length width,
            Length height,
            double naturalWidth,
            double naturalHeight,
            double measuredWidth,
            ComputedStyle style) {
        return IntrinsicSize.of(width, height, naturalWidth, naturalHeight, measuredWidth, style);
    }

    /// [IntrinsicSize#whenChanged].
    static DoubleConsumer whenChanged(double current, DoubleConsumer onChange) {
        return IntrinsicSize.whenChanged(current, onChange);
    }
}
