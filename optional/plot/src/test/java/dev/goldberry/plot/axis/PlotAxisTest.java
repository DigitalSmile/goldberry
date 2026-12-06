package dev.goldberry.plot.axis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class PlotAxisTest {

    @Test
    void mapsOppositeExtremesAndTheOriginInAFiniteRange() {
        var mapping = PlotAxis.fit(-Double.MAX_VALUE, Double.MAX_VALUE).map(20, 120);

        assertEquals(20, mapping.at(-Double.MAX_VALUE));
        assertEquals(70, mapping.at(0));
        assertEquals(120, mapping.at(Double.MAX_VALUE));
    }

    @Test
    void keepsAdjacentValuesDistinctAndCentresAConstantAxis() {
        var high = Double.MAX_VALUE;
        var low = Math.nextDown(high);
        var adjacent = PlotAxis.fit(low, high);
        var constant = PlotAxis.fit(high, high);

        assertEquals(List.of(low, high), adjacent.ticks());
        var mapping = adjacent.map(100, 10);
        assertEquals(100, mapping.at(low));
        assertEquals(10, mapping.at(high));
        assertEquals(List.of(high), constant.ticks());
        assertEquals(55, constant.map(100, 10).at(high));
    }

    @Test
    void roundsSubnormalTicksToOneZeroAndKeepsBothEndpoints() {
        var smallest = Double.MIN_VALUE;
        var axis = PlotAxis.fit(-smallest, smallest);

        assertEquals(List.of(-smallest, 0.0, smallest), axis.ticks());
    }
}
