package dev.goldberry.plot.grid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class NumericGridTest {

    @Test
    void ownsTheRowsAndKeepsTheirPhysicalCoordinates() {
        var low = new ArrayList<>(List.of(1.0, 3.0));
        var rows = new ArrayList<List<Double>>(List.of(low, List.of(-2.0, 5.0)));
        var grid = new NumericGrid(10, -5, .25, 4, rows);
        low.clear();
        rows.clear();

        assertEquals(2, grid.width());
        assertEquals(2, grid.height());
        assertEquals(10.25, grid.x(1));
        assertEquals(-1, grid.y(1));
        assertEquals(3, grid.value(1, 0));
        assertEquals(-2, grid.minimumValue());
        assertEquals(5, grid.maximumValue());
        assertThrows(UnsupportedOperationException.class, () -> grid.rows().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> grid.rows().getFirst().clear());
    }

    @Test
    void rejectsRaggedRowsNonfiniteSamplesAndUnrepresentableCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> new NumericGrid(0, 0, 1, 1, List.of(List.of())));
        assertThrows(
                IllegalArgumentException.class,
                () -> new NumericGrid(0, 0, 1, 1, List.of(List.of(1.0), List.of(1.0, 2.0))));
        assertThrows(IllegalArgumentException.class, () -> new NumericGrid(0, 0, 1, 1, List.of(List.of(Double.NaN))));

        var row = List.of(List.of(1.0, 2.0));
        assertThrows(IllegalArgumentException.class, () -> new NumericGrid(0, 0, 0, 1, row));
        assertThrows(IllegalArgumentException.class, () -> new NumericGrid(0, 0, 1, Double.POSITIVE_INFINITY, row));
        assertThrows(IllegalArgumentException.class, () -> new NumericGrid(Double.MAX_VALUE, 0, 1, 1, row));
        assertThrows(
                IllegalArgumentException.class, () -> new NumericGrid(Double.MAX_VALUE, 0, Double.MAX_VALUE, 1, row));
    }
}
