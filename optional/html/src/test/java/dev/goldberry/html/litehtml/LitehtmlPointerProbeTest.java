package dev.goldberry.html.litehtml;

import static dev.goldberry.html.litehtml.LitehtmlProbe.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.html.litehtml.RetainedDocument.Node;
import dev.goldberry.html.litehtml.RetainedDocument.Snapshot;
import dev.goldberry.render.model.LogicalRect;

class LitehtmlPointerProbeTest {

    @Test
    void hitRespectsOverflowClippingForBlockAndWrappedInlineLinks() throws Exception {
        try (var probe = open()) {
            var frame = probe.layout(240, 210);
            assertEquals(0xff237b44, frame.image().argb(92, 25));
            assertEquals(0xffffffff, frame.image().argb(113, 32));
            assertEquals(0xffffffff, frame.image().argb(30, 46));
            assertEquals(
                    List.of(LogicalRect.of(20, 24, 80, 16)),
                    link(frame, "clipped").regions());
            assertHit(probe, frame, 92, 25, "clipped", "clip.html");
            assertNull(probe.hit(frame, 113, 32), "link is clipped at the right edge");
            assertNull(probe.hit(frame, 30, 46), "link is clipped at the bottom edge");

            var fragments = link(frame, "wrapped-link").regions();
            assertEquals(2, fragments.size());
            assertEquals(172, fragments.getLast().bottom(), 0.01);
            assertHit(probe, frame, 30, 150, "wrapped-link", "#details");
            assertHit(probe, frame, 30, 167, "wrapped-link", "#details");
            assertNull(probe.hit(frame, 30, 175), "lower part of the second line is clipped");

            var resized = probe.layout(220, 210);
            assertNull(probe.hit(frame, 92, 25), "the previous frame can no longer be hit");
            assertHit(probe, resized, 92, 25, "clipped", "clip.html");
        }
    }

    @Test
    void hitUsesPaintOrderWhenAnotherLinkOrPlainBoxCoversALink() throws Exception {
        try (var probe = open()) {
            var frame = probe.layout(240, 210);
            assertEquals(0xffab2222, frame.image().argb(30, 108));
            assertEquals(0xff555555, frame.image().argb(70, 108));
            assertEquals(0xff123b9e, frame.image().argb(130, 108));
            assertHit(probe, frame, 30, 108, "lower", "lower.html");
            assertNull(probe.hit(frame, 70, 108), "a plain box covers the lower link");
            assertHit(probe, frame, 130, 108, "upper", "../notes?mode=all&page=2#files");
            assertHit(probe, frame, 172, 108, "lower", "lower.html");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hitDistinguishesClippedChildrenFromTheRoundedOwner(boolean upperIsLink) {
        var upper =
                upperIsLink ? "<a id='above' href='upper.html' aria-label='Upper link'></a>" : "<div id='above'></div>";
        var html = """
            <style>
              body { margin: 0; }
              main { display: block; position: relative; margin: 12px 0 0 14px; width: 160px; height: 128px; }
              a { display: block; }
              #below { position: absolute; inset: 0; width: 160px; height: 128px; z-index: 1; background: #ab2222; }
              #outer {
                position: absolute; left: 14px; top: 10px; z-index: 2; padding: 6px 8px;
                width: 110px; height: 90px; overflow: hidden; border-radius: 32px 0 0 0;
              }
              #inner { margin: 4px; width: 100px; height: 80px; overflow: hidden; border-radius: 0 28px 0 0; }
              #above { float: left; width: 100px; height: 80px; background: #123b9e; }
            </style>
            <main>
              <a id="below" href="lower.html" aria-label="Lower link"></a>
                  <div id="outer"><div id="inner">%s</div></div>
            </main>
            """.formatted(upper);
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "")) {
            var frame = probe.layout(200, 160);
            assertEquals(0xffab2222, frame.image().argb(29, 23), "outside the outer curve");
            assertEquals(0xffab2222, frame.image().argb(41, 33), "outer top-left cutout");
            assertEquals(0xffab2222, frame.image().argb(137, 35), "inner top-right cutout");
            assertEquals(0xff123b9e, frame.image().argb(79, 76), "center of the upper tile");
            assertHit(probe, frame, 29, 23, "below", "lower.html");
            assertNull(probe.hit(frame, 41, 33), "the outer box covers its child's clipped corner");
            assertNull(probe.hit(frame, 137, 35), "the outer box covers the inner cutout");
            if (upperIsLink) {
                assertHit(probe, frame, 79, 76, "above", "upper.html");
            } else {
                assertNull(probe.hit(frame, 79, 76), "the plain tile covers the lower link");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hitFitsTheContentAndBorderCurvesIndependently(boolean withChild) {
        var child = withChild ? "<a id='child' href='child.html' aria-label='Child link'></a>" : "";
        var html = """
            <style>
              body { margin: 0; }
              #under {
                position: absolute; left: 0; top: 0; width: 180px; height: 140px;
                z-index: 1; background: #ab2222;
              }
              #stack { position: absolute; left: 20px; top: 20px; width: 0; height: 0; z-index: 2; }
              #owner {
                float: left; width: 10px; height: 100px; padding-right: 90px;
                overflow: hidden; border-radius: 100px 0 0 0;
              }
              #child { display: block; width: 10px; height: 100px; background: #123b9e; }
            </style>
            <a id="under" href="lower.html" aria-label="Lower link"></a>
            <div id="stack"><div id="owner">%s</div></div>
            """.formatted(child);
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "")) {
            var frame = probe.layout(200, 160);
            if (withChild) {
                assertEquals(0xff123b9e, frame.image().argb(28, 30));
                assertHit(probe, frame, 28, 30, "child", "child.html");
            } else {
                assertEquals(0xffab2222, frame.image().argb(28, 30));
                assertHit(probe, frame, 28, 30, "under", "lower.html");
            }
        }
    }

    @Test
    void ariaHiddenLinkCanBeHitWithoutAProjectedNode() throws Exception {
        try (var probe = open()) {
            var frame = probe.layout(240, 210);
            assertTrue(frame.nodes().stream().noneMatch(node -> node.id().equals("visual-only")));
            assertHit(probe, frame, 203, 46, "visual-only", "#visual");
        }
    }

    @Test
    void hiddenDocumentRootHasNoHitTarget() {
        var html = "<style>html { display: none; }</style><a href='hidden.html'>Hidden</a>";
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "")) {
            var frame = probe.layout(120, 80);
            assertTrue(frame.nodes().isEmpty());
            assertNull(probe.hit(frame, 20, 20));
        }
    }

    private static RetainedDocument open() throws Exception {
        return new RetainedDocument(LitehtmlProbe.library(), resource("pointer.html"), resource("pointer.css"));
    }

    private static void assertHit(
            RetainedDocument probe, Snapshot frame, float x, float y, String id, String destination) {
        var link = probe.hit(frame, x, y);
        assertNotNull(link, () -> "expected " + id + " at " + x + ", " + y);
        assertEquals(id, link.id());
        assertEquals(destination, link.destination());
    }

    private static Node link(Snapshot frame, String id) {
        return frame.nodes().stream()
                .filter(node -> node.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
