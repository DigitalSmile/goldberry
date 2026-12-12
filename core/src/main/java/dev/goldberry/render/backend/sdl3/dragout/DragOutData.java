package dev.goldberry.render.backend.sdl3.dragout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.input.dragout.DragOffer;
import dev.goldberry.input.dragout.DragOperation;
import dev.goldberry.input.dragout.DragPicture;
import dev.goldberry.log.Logs;
import dev.goldberry.natives.desktop.dragout.DragAction;
import dev.goldberry.natives.desktop.dragout.DragData;
import dev.goldberry.natives.desktop.dragout.DragIcon;
import dev.goldberry.render.dragout.OfferedData;
import dev.goldberry.render.model.DisplayScale;
import dev.goldberry.render.model.PixelFormat;

/// An offer as the platforms' drag sources take it, the same on X11, Wayland
/// and Windows: types and bytes, the actions in the platform's words, an
/// image written to a file for the targets that take only files, and the
/// picture as pixels.
public final class DragOutData {

    private static final Logger LOG = Logs.of(DragOutData.class);

    /// The old X11 name for UTF-8 text, which X11 clients ask by and Wayland
    /// toolkits that bridge to X11 (GTK, SDL) still accept.
    static final String UTF8_STRING = "UTF8_STRING";

    private DragOutData() {}

    /// The offer's types and bytes, with `UTF8_STRING` beside UTF-8 text.
    public static DragData data(DragOffer offer) {
        var offered = OfferedData.of(offer);
        var types = new ArrayList<>(offered.types());
        int utf8 = types.indexOf(OfferedData.TEXT_UTF8);
        boolean addAlias = utf8 >= 0 && !types.contains(UTF8_STRING);
        if (addAlias) {
            types.add(Math.max(utf8, types.indexOf(OfferedData.TEXT)) + 1, UTF8_STRING);
        }
        var list = List.copyOf(types);
        return new DragData() {
            @Override
            public List<String> types() {
                return list;
            }

            @Override
            public byte @Nullable [] bytes(String mime) {
                var type = addAlias && UTF8_STRING.equals(mime) ? OfferedData.TEXT_UTF8 : mime;
                return offered.bytes(type).orElse(null);
            }
        };
    }

    /// What a target may do, in the platform's words.
    public static Set<DragAction> actions(DragOffer offer) {
        var actions = EnumSet.noneOf(DragAction.class);
        for (var operation : offer.operations()) {
            actions.add(
                    switch (operation) {
                        case COPY -> DragAction.COPY;
                        case MOVE -> DragAction.MOVE;
                        case LINK -> DragAction.LINK;
                    });
        }
        return actions;
    }

    /// What the target did, in the toolkit's words, or null where it did not say.
    public static @Nullable DragOperation operation(@Nullable DragAction action) {
        return action == null
                ? null
                : switch (action) {
                    case COPY -> DragOperation.COPY;
                    case MOVE -> DragOperation.MOVE;
                    case LINK -> DragOperation.LINK;
                };
    }

    /// Only offers without files need a temporary PNG for file-only targets.
    /// It lasts until the process exits.
    public static DragOffer withImageFile(DragOffer offer) {
        var image = offer.image();
        if (image == null || !offer.files().isEmpty()) {
            return offer;
        }
        Path file = null;
        try {
            var png = image.get();
            file = Files.createTempFile("goldberry-drag-", ".png");
            Files.write(file, png);
            file.toFile().deleteOnExit();
            return offer.withFiles(file);
        } catch (IOException | RuntimeException e) {
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException | RuntimeException cleanup) {
                    e.addSuppressed(cleanup);
                }
            }
            LOG.warn("a drag's image could not be written to a file; it is offered as image/png only", e);
            return offer;
        }
    }

    /// The picture as a platform takes it, at `scale` physical pixels to a
    /// logical one, or null when there is none or it is not premultiplied BGRA.
    public static @Nullable DragIcon icon(@Nullable DragPicture picture, int scale) {
        if (picture == null) {
            return null;
        }
        var pixels = picture.pixels();
        if (pixels.format() != PixelFormat.BGRA32_PREMULTIPLIED) {
            LOG.debug("a drag picture in {} is not shown", pixels.format());
            return null;
        }
        return new DragIcon(
                pixels.size().width(),
                pixels.size().height(),
                pixels.stride(),
                pixels.pixels(),
                picture.hotspotX(),
                picture.hotspotY(),
                scale);
    }

    /// `scale` as a whole number of physical pixels to a logical one, as a
    /// Wayland buffer and an `NSImage` of the picture take it: 1 where the
    /// window's scale is fractional, so the picture shows at its pixel size.
    public static int wholeScale(DisplayScale scale) {
        var factor = scale.factor();
        var whole = Math.round(factor);
        return whole >= 1 && Math.abs(factor - whole) < 1e-3f ? whole : 1;
    }
}
