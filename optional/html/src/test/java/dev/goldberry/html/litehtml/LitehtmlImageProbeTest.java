package dev.goldberry.html.litehtml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import dev.goldberry.bind.Observable;
import dev.goldberry.bind.Property;
import dev.goldberry.image.Image;
import dev.goldberry.offscreen.Offscreen;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;

@Timeout(20)
class LitehtmlImageProbeTest {

    private static final String BADGE = "images/badge+original.png?theme=light#glyph";
    private static final int PAPER = 0xffffffff;
    private static final int BADGE_BLUE = 0xff2d87b9;
    private static final int ALT_INK = 0xff733317;

    @Test
    void preparedImageSuppliesItsIntrinsicSizeAndPaintAcrossRetainedResize() {
        var image = badge();
        var resolved = new ArrayList<String>();
        var html = """
            <style>
              html, body { margin: 0; background-color: #ffffff; }
              #flow { position: absolute; left: 16px; top: 12px; }
              #flow a, #flow img { display: block; }
              #marker { display: block; width: 8px; height: 7px; background-color: #24292c; }
              #background {
                position: absolute; left: 80px; top: 12px; width: 40px; height: 26px;
                background-color: #dce7ed;
                background-image: url("%s"); background-repeat: no-repeat; background-size: 34px 22px;
                background-position: -4px 6px;
              }
              @media (max-width: 140px) { #flow { left: 32px; top: 20px; } }
            </style>
            <div id="flow">
              <a id="badge" href="#badge"><img src="%s" alt="Badge &lt;x&gt;&amp;"></a>
              <a id="marker" href="#marker" aria-label="Next"></a>
            </div>
            <div id="background"></div>
            """.formatted(BADGE, BADGE);
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "", name -> {
            resolved.add(name);
            return BADGE.equals(name) ? image : null;
        })) {
            var wideFrame = probe.layout(180, 90);
            var wide = wideFrame.image();
            assertEquals(BADGE_BLUE, wide.argb(32, 13), "the last column of the 17px image");
            assertEquals(PAPER, wide.argb(33, 13));
            assertEquals(BADGE_BLUE, wide.argb(17, 22), "the last row of the 11px image");
            assertEquals(0xff24292c, wide.argb(17, 23), "the next flow element follows the intrinsic height");
            assertEquals(BADGE_BLUE, wide.argb(109, 36), "the same prepared image paints a scaled background");
            assertEquals(0xffdce7ed, wide.argb(111, 36), "the image leaves the rest of the background visible");
            assertEquals(PAPER, wide.argb(77, 20), "the offset image is clipped at the left edge");
            assertEquals(PAPER, wide.argb(82, 39), "the offset image is clipped at the bottom edge");
            assertEquals("Badge <x>&", wideFrame.nodes().getFirst().name());

            var narrow = probe.layout(120, 90).image();
            assertEquals(PAPER, narrow.argb(17, 13));
            assertEquals(BADGE_BLUE, narrow.argb(48, 21));
            assertEquals(PAPER, narrow.argb(49, 21));
            assertEquals(0xff24292c, narrow.argb(33, 31));
            assertEquals(BADGE_BLUE, narrow.argb(109, 36));
            assertEquals(List.of(BADGE), resolved);
        }
    }

    @Test
    void reportsResolverFailureAndPreservesTheLastRaster() {
        var problem = new IllegalArgumentException("resolver failed");
        var html = """
            <style>
              .tile { width: 40px; height: 40px; background-color: #dce7ed; }
              @media (max-width: 140px) { .tile { background-image: url(problem.png); } }
            </style>
            <div class="tile"></div>
            """;
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "", _ -> {
            throw problem;
        })) {
            var wide = probe.layout(180, 90);
            var failure = assertThrows(IllegalStateException.class, () -> probe.layout(120, 90));
            assertSame(problem, failure.getCause().getCause());
            assertEquals(0xffdce7ed, wide.image().argb(20, 20));
            assertThrows(IllegalStateException.class, () -> probe.layout(180, 90));
        }
    }

    @Test
    void unresolvedImagesDrawAuthorAltAndUnresolvedBackgroundsLeaveTheFill() {
        var missing = "file:./unavailable\timage.png";
        var encodedMissing = "file:./unavailable&#9;image.png";
        var background = "https://example.invalid/unavailable.png";
        var requested = new ArrayList<String>();
        var html = """
            <style>
              html, body { margin: 0; background-color: #ffffff; }
              #panel {
                position: absolute; left: 16px; top: 12px; width: 148px; height: 58px;
                background-color: #dce7ed; background-image: url("%s");
              }
              img { display: block; width: 142px; height: 24px; color: #733317; font-size: 16px; }
              a { display: block; }
            </style>
            <div id="panel">
              <a href="#preview"><img src="%s" alt="No &lt;preview&gt;&amp;"></a>
              <img src="%s" alt="">
            </div>
            """.formatted(background, encodedMissing, encodedMissing);
        try (var probe = new RetainedDocument(LitehtmlProbe.library(), html, "", name -> {
            requested.add(name);
            return null;
        })) {
            var snapshot = probe.layout(180, 90);
            var frame = snapshot.image();
            assertEquals(0xffdce7ed, frame.argb(150, 67));
            assertEquals(PAPER, frame.argb(14, 67));
            assertTrue(hasAltInk(frame, 12, 36), "the author's alt text is visible");
            assertFalse(hasAltInk(frame, 36, 60), "an empty alt has no text to paint");
            assertEquals("No <preview>&", snapshot.nodes().getFirst().name());
            probe.layout(174, 90);
            assertEquals(Set.of(missing, background), Set.copyOf(requested));
            assertEquals(2, requested.size(), "the document memoizes unresolved names too");
        }
    }

    @Test
    void replacingTheMountedResolverRefreshesAnUnresolvedImage() throws Exception {
        var html = """
            <style>
              html, body { margin: 0; background-color: #ffffff; }
              img { position: absolute; left: 16px; top: 12px; }
            </style>
            <img src="%s" alt="">
            """.formatted(BADGE);
        var ui = new LinkedBlockingQueue<Runnable>();
        var released = new AtomicReference<CompletionStage<@Nullable Void>>();
        var unresolved = RetainedPane.of(LitehtmlProbe.library(), html, "")
                .images(_ -> null)
                .dispatchOn(ui::add)
                .onFailure(problem -> fail("layout failed", problem))
                .onMount(released::set);
        var image = badge();
        var view = Property.of(unresolved);
        try (var session = Offscreen.of(180, 90).session(new CurrentView(view))) {
            deliver(ui);
            assertEquals(PAPER, session.frame().argb(17, 13));

            view.set(unresolved.images(name -> {
                assertTrue(Thread.currentThread().isVirtual());
                return BADGE.equals(name) ? image : null;
            }));
            session.frame();
            deliver(ui);
            assertEquals(BADGE_BLUE, session.frame().argb(17, 13));
        }
        var completion = released.get();
        assertNotNull(completion);
        completion.toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private static Image badge() {
        var pixels = new int[17 * 11];
        Arrays.fill(pixels, BADGE_BLUE);
        return Image.ofArgb(17, 11, pixels);
    }

    private static boolean hasAltInk(Image image, int top, int bottom) {
        for (int y = top; y < bottom; y++) {
            for (int x = 16; x < 164; x++) {
                if (image.argb(x, y) == ALT_INK) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void deliver(LinkedBlockingQueue<Runnable> ui) throws InterruptedException {
        var delivery = ui.poll(5, TimeUnit.SECONDS);
        assertNotNull(delivery, "the worker did not deliver a layout");
        delivery.run();
    }

    private record CurrentView(Observable<RetainedPane> view) implements Widget.Stateless {

        @Override
        public Observable<?> binding() {
            return view;
        }

        @Override
        public Widget build(BuildContext context) {
            return view.get();
        }
    }
}
