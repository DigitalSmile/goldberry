package dev.goldberry.example.ui.content;

import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.content.ImageSource;
import dev.goldberry.html.view.HtmlLayoutView;
import dev.goldberry.html.view.HtmlView;
import dev.goldberry.image.Image;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.scroll.Scroll;
import dev.goldberry.widgets.overlay.dialog.Dialog;
import dev.goldberry.widgets.overlay.dialog.DialogAction;
import dev.goldberry.widgets.text.Text;

/// A prepared offline document with application-owned link actions.
final class HtmlEnginePreview {

    static final String OPEN_ID = "html-offline-open";
    static final String DIALOG_ID = "html-offline-dialog";
    static final String PANE_ID = "html-offline-pane";
    static final String STATUS_ID = "html-offline-status";
    static final String FALLBACK_ID = "html-offline-fallback";
    static final String IMAGE_NAME = "sea.png";

    private static final String PAGE = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <title>Coast station briefing</title>
          <style>
            html, body { margin: 0; background-color: #edf5f8; color: #23384d; font-size: 15px; }
            main { display: block; padding: 18px; }
            h1 { margin: 0 0 10px; font-size: 23px; }
            p { margin: 0 0 14px; }
            img { display: block; width: 144px; height: 96px; margin: 0 0 14px; }
            a { color: #174e82; }
            @media (min-width: 430px) { img { float: right; margin-left: 18px; } }
          </style>
        </head>
        <body>
          <main aria-label="Coast station briefing">
            <img src="sea.png" alt="Illustration of the shore">
            <h1>Coast station briefing</h1>
            <p>Field notes for this afternoon’s shoreline survey.</p>
                <p><a id="coast-tides" href="briefing/tides">Tide window</a> ·
                   <a id="coast-route" href="briefing/route">Survey route</a></p>
          </main>
        </body>
        </html>
        """;

    private HtmlEnginePreview() {}

    static Dialog dialog(@Nullable Image photo) {
        var available = HtmlLayoutView.isAvailable();
        var mode = Property.of(available ? "HTML layout engine" : "Widget preview · HTML layout engine unavailable");
        var status = Property.of("Press Tab to reach a link, then Enter to open its field note.");
        ImageSource images = name -> IMAGE_NAME.equals(name) ? photo : null;
        Consumer<String> openNote = destination -> status.set(
                switch (destination) {
                    case "briefing/tides" -> "Tide window · Take the lower steps before 15:10.";
                    case "briefing/route" -> "Survey route · Follow the marked path from the east gate.";
                    default -> destination;
                });
        var fallback = new Scroll(HtmlView.of(PAGE).images(images).onLink(openNote))
                .id(FALLBACK_ID)
                .tabStopOnlyWhenScrollable();
        var content = Property.<Widget>of(fallback);
        if (available) {
            content.set(HtmlLayoutView.of(PAGE).images(images).onLink(openNote).onFailure(problem -> {
                System.getLogger(HtmlEnginePreview.class.getName())
                        .log(System.Logger.Level.WARNING, "Offline HTML layout failed", problem);
                mode.set("Widget preview · HTML layout engine failed");
                content.set(fallback);
            }));
        }
        return new Dialog(
                        "Offline HTML preview",
                        Text.of(mode),
                        new Column(List.of(new Preview(content)), Attributes.NONE.id(PANE_ID)),
                        Text.of(status).id(STATUS_ID),
                        new DialogAction("Close", DialogAction.Role.DISMISSIVE, () -> {}))
                .id(DIALOG_ID);
    }

    private record Preview(Observable<Widget> content) implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return content;
        }

        @Override
        public Widget build(BuildContext context) {
            return content.get();
        }
    }
}
