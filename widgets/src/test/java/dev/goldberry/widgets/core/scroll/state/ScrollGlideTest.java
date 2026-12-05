package dev.goldberry.widgets.core.scroll.state;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScrollGlideTest {

    @Test
    @DisplayName("a glide requests frames from its start through arrival")
    void asksUntilArrival() {
        var glide = new ScrollGlide();
        assertFalse(glide.isAnimating());

        glide.start(0, 0, 0, 100);
        assertTrue(glide.isAnimating());
        glide.stamp(0, false);
        assertTrue(glide.isAnimating());

        glide.stamp(ScrollGlide.DURATION_MILLIS, false);
        assertFalse(glide.isAnimating());
    }
}
