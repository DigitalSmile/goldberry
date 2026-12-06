package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.goldberry.html.litehtml.RetainedDocument.Node;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;

class RetainedProbeTest {

    @Test
    void rendersAndReflowsOneDocumentUntilClosed() throws Exception {
        var probe = new RetainedDocument(LitehtmlProbe.library(), resource("links.html"), resource("links.css"));
        try (probe) {
            assertThrows(IllegalArgumentException.class, () -> probe.layout(4096, 4096));
            var wide = probe.layout(640, 300);
            var narrow = probe.layout(320, 400);
            var restored = probe.layout(640, 300);

            assertEquals(320, narrow.image().width());
            assertEquals(400, narrow.image().height());
            assertEquals(1, playbook(wide).regions().size());
            var wrapped = playbook(narrow);
            assertEquals(2, wrapped.regions().size());
            assertEquals("../ops/readiness", wrapped.destination());
            assertTrue(wrapped.regions().getFirst().top()
                    > playbook(wide).regions().getFirst().top());
            assertEquals(wide.nodes(), restored.nodes());
            assertEquals(
                    -1,
                    wide.image()
                            .pixels()
                            .pixels()
                            .mismatch(restored.image().pixels().pixels()));
        }
        assertThrows(IllegalStateException.class, () -> probe.layout(640, 300));
        probe.close();
    }

    @Test
    void keepsSemanticIdentitiesWhenAnEarlierDuplicateBecomesHidden() {
        var html = """
            <style>@media (max-width: 400px) { .wide { display: none; } }</style>
            <h1>Overview</h1>
            <p class="wide"><a id="shared" href="wide.html">Wide link</a></p>
            <nav aria-label="Resources">
              <section aria-label="Guides">
                <a id="shared" href="guide.html">Read the guide</a>
                <a href="help.html">Help</a>
              </section>
            </nav>
            <p><a id="litehtml-node-1" href="updates.html">Updates</a></p>
            """;
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "")) {
            var wide = probe.layout(640, 300);
            var narrow = probe.layout(320, 400);

            assertEquals(
                    List.of("Overview", "Wide link", "Resources", "Guides", "Read the guide", "Help", "Updates"),
                    wide.nodes().stream().map(Node::name).toList());
            assertEquals(
                    wide.nodes().size(),
                    wide.nodes().stream().map(Node::id).distinct().count());
            assertEquals(
                    wide.nodes().stream()
                            .filter(node -> !node.name().equals("Wide link"))
                            .map(Node::id)
                            .toList(),
                    narrow.nodes().stream().map(Node::id).toList());
            var navigation = narrow.nodes().get(1);
            var section = narrow.nodes().get(2);
            var guide = narrow.nodes().get(3);
            assertEquals("group", navigation.role());
            assertEquals(navigation.id(), section.parentId());
            assertEquals(section.id(), guide.parentId());
            assertEquals("guide.html", guide.destination());
            assertTrue(narrow.nodes().stream()
                    .filter(node -> node.role().equals("link"))
                    .allMatch(link -> !link.regions().isEmpty()));
        }
    }

    @Test
    void paintsADocumentWithoutSemanticNodes() {
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), "<p>A short note</p>", "")) {
            var snapshot = probe.layout(320, 200);
            assertEquals(List.of(), snapshot.nodes());
            assertEquals(320, snapshot.image().width());
        }
    }

    private static Node playbook(Snapshot frame) {
        return frame.nodes().stream()
                .filter(node -> node.id().equals("playbook"))
                .findFirst()
                .orElseThrow();
    }
}
