package dev.goldberry.example.ui.media.cards;

import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.example.ui.media.MediaDesk;
import dev.goldberry.example.ui.media.MediaDocs;
import dev.goldberry.example.ui.media.MediaKind;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.toggle.Toggle;

/// The **A decoder written in Java** card: the application's own
/// `DecoderProvider`, its switch, and a sample only it is asked about first.
///
/// Read more: [Bringing a codec](https://goldberry.dev/docs/components/media.html#bringing-a-codec).
///
/// @param kind    which screen
/// @param enabled whether the decoder claims PCM
/// @param desk    what a press asks for
public record JavaDecoderCard(MediaKind kind, boolean enabled, MediaDesk desk) implements Widget.Stateless {

    @Override
    public Widget build(BuildContext context) {
        return new ShowcaseCard(
                        kind.id("java-decoder"),
                        "A decoder written in Java",
                        "An application brings a codec as a DecoderProvider, asked before the built-in decoders. This one decodes"
                                + " 16-bit PCM in Java: play the chime, then switch it off and the same file plays"
                                + " through the built-in PCM decoder. The Status card names the decoder.",
                        MediaDocs.CODEC)
                .of(
                        new Toggle("Decode PCM in Java", enabled, desk::setJavaDecoder).id(kind.id("java-toggle")),
                        new Button("Play the chime", () -> desk.open("java")).id(kind.id("java-chime")));
    }
}
