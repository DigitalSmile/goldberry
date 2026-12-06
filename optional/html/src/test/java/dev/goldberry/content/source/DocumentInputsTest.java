package dev.goldberry.content.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.RendererRequirement;
import dev.goldberry.bind.Property;
import dev.goldberry.bind.registry.BindingRegistry;
import dev.goldberry.content.DocumentSource;
import dev.goldberry.html.Html;
import dev.goldberry.html.model.HtmlDocument;
import dev.goldberry.html.view.HtmlView;
import dev.goldberry.kdl.KdlParser;
import dev.goldberry.markdown.Markdown;
import dev.goldberry.markdown.MarkdownSyntax;
import dev.goldberry.markdown.view.MarkdownView;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.Widgets;
import dev.goldberry.widgets.markup.Named;
import dev.goldberry.widgets.markup.Wiring;

class DocumentInputsTest {

    @Test
    void htmlReadsItsNamedSourceOnceAndUsesItWhenTheBindingIsNull() {
        var reads = new AtomicInteger();
        var wiring = wiring(() -> {
            reads.incrementAndGet();
            return "<h1>Help</h1>";
        });
        var draft = Property.<String>of(null);
        wiring.bindings().bind("draft", draft);
        var view = assertInstanceOf(HtmlView.class, inflate("html-view src=\"help\" bind=\"draft\"", wiring));
        var fallback = Html.parse("<h1>Help</h1>");

        assertEquals(fallback, view.resolved());
        draft.set("<p>Edited</p>");
        assertEquals(Html.parse("<p>Edited</p>"), view.resolved());
        draft.set("");
        assertSame(HtmlDocument.EMPTY, view.resolved());
        draft.set(null);
        assertEquals(fallback, view.resolved());
        assertEquals(1, reads.get());
    }

    @Test
    void markdownParsesItsNamedSourceUsingTheSelectedDialect() {
        RendererRequirement.enforce();
        var text = "~~plain in CommonMark~~";
        var view = assertInstanceOf(
                MarkdownView.class, inflate("markdown-view src=\"help\" syntax=\"commonmark\"", wiring(() -> text)));

        assertEquals(Markdown.parse(text, MarkdownSyntax.commonMark()), view.resolved());
    }

    @Test
    void strictWiringRejectsUnknownNamesAndOtherObjectTypes() {
        assertThrows(IllegalArgumentException.class, () -> inflate("html-view src=\"absent\"", wiring(() -> "")));
        var wiring = Wiring.none().with(Named.strict().bind("help", "a string instead of a source"));
        assertThrows(IllegalArgumentException.class, () -> inflate("markdown-view src=\"help\"", wiring));
    }

    @Test
    void lenientMarkupPreviewAcceptsAnUnwiredSource() {
        var view = assertInstanceOf(HtmlView.class, inflate("html-view src=\"help\"", Wiring.none()));

        assertSame(HtmlDocument.EMPTY, view.resolved());
    }

    @ParameterizedTest
    @ValueSource(strings = {"html-view src=\" \"", "markdown-view src=42", "html-view \"literal\" src=\"help\""})
    void invalidSourceMarkupIsRejected(String markup) {
        assertThrows(IllegalArgumentException.class, () -> inflate(markup, Wiring.none()));
    }

    private static Wiring wiring(DocumentSource source) {
        var bindings = BindingRegistry.strict();
        var defaults = Wiring.none();
        return new Wiring(
                defaults.actions(), defaults.icons(), bindings, Named.strict().bind("help", source));
    }

    private static Widget inflate(String markup, Wiring wiring) {
        return Widgets.inflater(wiring).inflate(KdlParser.parse(markup).getFirst());
    }
}
