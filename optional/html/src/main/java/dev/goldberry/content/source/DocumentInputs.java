package dev.goldberry.content.source;

import java.util.Objects;

import dev.goldberry.content.DocumentSource;
import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;
import dev.goldberry.widgets.markup.Wiring;

public final class DocumentInputs {

    private DocumentInputs() {}

    public static String text(KdlNode node, Wiring wiring) {
        var src = node.property("src");
        if (src.isEmpty()) {
            return Wiring.label(node);
        }
        if (!(src.get() instanceof KdlValue.Str(var name)) || name.isBlank()) {
            throw new IllegalArgumentException(node.name() + " src= requires a nonempty document name");
        }
        if (node.argument().isPresent()) {
            throw new IllegalArgumentException(node.name() + " takes either a document argument or src=");
        }
        var source = wiring.named().resolve(name, DocumentSource.class);
        return source == null ? "" : Objects.requireNonNull(source.text(), "document source text");
    }
}
