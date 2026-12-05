package dev.goldberry.input.hit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

import dev.goldberry.css.value.Affine;
import dev.goldberry.render.Cursor;
import dev.goldberry.render.model.LogicalRect;

class PaintedRegionTest {

    @Test
    void paintedBoundsIncludeEveryTransformedCorner() {
        var rotate = new Affine(0, 1, -1, 0, 100, 0);
        var reflect = new Affine(-1, 0, 0, 1, 80, 0);

        assertEquals(LogicalRect.of(40, 10, 40, 30), region(rotate, 30).painted());
        assertEquals(LogicalRect.of(40, 20, 30, 40), region(reflect, 30).painted());
    }

    @Test
    void rotatingAZeroWidthRegionDoesNotMakeItVisible() {
        assertFalse(region(Affine.rotate(Math.PI / 4), 0).isVisible());
    }

    private static HitTest.Region region(Affine transform, float width) {
        return new HitTest.Region(new Object(), Cursor.DEFAULT, 10, 20, width, 40, transform.invert());
    }
}
