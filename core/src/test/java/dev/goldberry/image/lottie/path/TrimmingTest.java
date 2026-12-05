package dev.goldberry.image.lottie.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Lottie path trimming")
class TrimmingTest {

    private static Contour line() {
        return Contour.at(0, 0).lineTo(100, 0);
    }

    @Test
    @DisplayName("keep the stretch between start and end")
    void range() {
        var kept = Trimming.each(List.of(line()), 0.25, 0.5, 0);
        assertEquals(1, kept.size());
        var lengths = kept.getFirst().segmentLengths();
        assertEquals(25, lengths[0], 0.1);
    }

    @Test
    @DisplayName("a whole range keeps the path, and an empty one keeps nothing")
    void wholeAndEmpty() {
        var path = List.of(line());
        assertEquals(path, Trimming.each(path, 0, 1, 0));
        assertTrue(Trimming.each(path, 0.4, 0.4, 0).isEmpty());
        assertNull(Trimming.range(0, 1, 0.3), "a whole range, however offset, is everything");
    }

    @Test
    @DisplayName("wraps past the end of a closed path as one run")
    void wraps() {
        var square = Contour.at(0, 0)
                .lineTo(100, 0)
                .lineTo(100, 100)
                .lineTo(0, 100)
                .lineTo(0, 0)
                .close();
        var kept = Trimming.each(List.of(square), 0.875, 1, 0.25);
        assertEquals(1, kept.size(), "the two pieces either side of the start are joined");
        var total = 0.0;
        for (var length : kept.getFirst().segmentLengths()) {
            total += length;
        }
        assertEquals(50, total, 0.01);
    }

    @Test
    @DisplayName("laid end to end, each path keeps its own share")
    void together() {
        var range = Objects.requireNonNull(Trimming.range(0.25, 0.75, 0));
        var shares = Trimming.together(List.of(line(), line()), range[0], range[1]);
        assertEquals(2, shares.size());
        assertEquals(50, shares.get(0).getFirst().segmentLengths()[0], 0.01);
        assertEquals(50, shares.get(1).getFirst().segmentLengths()[0], 0.01);
    }
}
