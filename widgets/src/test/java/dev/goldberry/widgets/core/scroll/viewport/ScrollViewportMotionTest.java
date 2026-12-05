package dev.goldberry.widgets.core.scroll.viewport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.RendererRequirement;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.scroll.Scroll;
import dev.goldberry.widgets.core.scroll.ScrollAxis;
import dev.goldberry.widgets.core.scroll.ScrollHarness;
import dev.goldberry.widgets.text.Text;

class ScrollViewportMotionTest {

    @Test
    @DisplayName("a viewport whose bars are fading asks for the next frame")
    void wheelingAsksForFrames() {
        RendererRequirement.enforce();
        var rows = new Column(Collections.nCopies(20, new Text("row")).toArray(Widget[]::new));
        var scroll = new Scroll(List.of(rows), ScrollAxis.VERTICAL, Attributes.NONE.id("scroll"));

        try (var harness = new ScrollHarness(scroll)) {
            var viewport = harness.element("scroll");
            assertFalse(
                    assertInstanceOf(ScrollViewport.class, viewport.widget()).isAnimating());

            harness.wheel(1);

            assertTrue(
                    assertInstanceOf(ScrollViewport.class, viewport.widget()).isAnimating(),
                    "the bars have to fade out and nothing will ask for the frames to do it in");
        }
    }
}
