package dev.goldberry.widgets.data.intervalchart;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import dev.goldberry.kdl.KdlNode;
import dev.goldberry.kdl.KdlValue;

/// Input checks shared by the two interval marks and their markup inflaters.
public final class IntervalValues {

    private IntervalValues() {}

    public static void name(String value, String what) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " cannot be blank");
        }
    }

    public static void range(Instant start, Instant end) {
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("an interval's end must be after its start");
        }
        try {
            // The common axis places its ticks in epoch milliseconds.
            var _ = start.toEpochMilli();
            var _ = end.toEpochMilli();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("interval times exceed the chart's time axis", exception);
        }
    }

    public static String argument(KdlNode node) {
        if (node.arguments().size() == 1 && node.arguments().getFirst() instanceof KdlValue.Str(String value)) {
            return value;
        }
        throw new IllegalArgumentException(node.name() + " needs one label at " + node.position());
    }

    public static String required(KdlNode node, String property) {
        if (node.property(property).orElse(null) instanceof KdlValue.Str(String value)) {
            return value;
        }
        throw new IllegalArgumentException(node.name() + " needs a string " + property + "= at " + node.position());
    }

    public static Instant time(KdlNode node, String property) {
        var value = required(node, property);
        try {
            return Instant.parse(value);
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException(
                    "invalid " + property + "= at " + node.position() + ": " + value, exception);
        }
    }

    public static ZoneId zone(KdlNode node) {
        return switch (node.property("zone").orElse(null)) {
            case null -> ZoneOffset.UTC;
            case KdlValue.Str(String value) -> parseZone(node, value);
            default -> throw new IllegalArgumentException("zone= needs a time zone ID at " + node.position());
        };
    }

    private static ZoneId parseZone(KdlNode node, String value) {
        try {
            return ZoneId.of(value);
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("invalid zone= at " + node.position() + ": " + value, exception);
        }
    }
}
