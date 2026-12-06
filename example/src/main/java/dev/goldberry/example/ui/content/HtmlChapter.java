package dev.goldberry.example.ui.content;

import java.util.List;
import java.util.Objects;

import dev.goldberry.content.ImageSource;
import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.ui.gallery.GalleryContext;
import dev.goldberry.example.ui.gallery.cards.ScreenHeader;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.overlay.dialog.Dialogs;

/// The **HTML** screen: an editor on the left, the same page rendered on the right,
/// live.
///
/// [MarkdownChapter]'s twin, one tab along, over the same binding: `html.kdl` is a
/// `text-area` writing `html.source`, an `html-view` reading it, and a `text`
/// bound to what the last pressed link handed over. What differs between the two
/// screens is what differs between the two views: the parser, and the vocabulary.
///
/// A separate dialog shows an offline document through the HTML layout engine
/// when its classifier is available.
///
/// Read more: [`html-view`](https://goldberry.dev/docs/components/content.html#html-view).
///
/// @param context what the screen is built from
public record HtmlChapter(GalleryContext context) implements Widget.Stateless {

    /// The section this screen mirrors.
    static final DocLink CHAPTER = DocLink.to("components/content", "html-view");

    /// What the header says the screen is for.
    static final String SUMMARY = "Edit HTML on the left and see the themed widget preview on the right."
            + " Open the offline preview to try the optional HTML layout engine.";

    @Override
    public Widget build(BuildContext buildContext) {
        var host = buildContext.host();
        var offline = new Button(
                        "Open offline preview",
                        () -> host.ifPresent(window -> {
                            var assets = Objects.requireNonNull(
                                    context.model().named().resolve("app.assets", ImageSource.class));
                            Dialogs.show(window, HtmlEnginePreview.dialog(assets.image(HtmlEnginePreview.IMAGE_NAME)));
                        }))
                .id(HtmlEnginePreview.OPEN_ID);
        return new Column(
                List.of(
                        new ScreenHeader("HTML", SUMMARY, CHAPTER),
                        offline,
                        context.documents().document("html.kdl")),
                Attributes.NONE.id("screen-html").classes("screen", "fills"));
    }
}
