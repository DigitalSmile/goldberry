package dev.goldberry.widgets.form.datepicker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.goldberry.widgets.panel.calendar.DateSelection;

/// What a `date-picker`'s field says and what it makes of what was typed —
/// with no widget, no font and no frame.
class DateFormatTest {

    private static final DateFormat ISO = DateFormat.of(DateTimeFormatter.ISO_LOCAL_DATE);

    private static LocalDate day(int of) {
        return LocalDate.of(2026, 9, of);
    }

    @Nested
    @DisplayName("one date")
    class Single {

        @Test
        @DisplayName("is written and read back with the same formatter")
        void roundTrip() {
            var written = ISO.format(day(14));

            assertEquals("2026-09-14", written);
            assertEquals(day(14), ISO.parse(written, DateSelection.Mode.SINGLE).first());
        }

        /// The three answers are genuinely different and the field acts
        /// differently on each: blank clears the value, rubbish leaves the last
        /// one alone.
        @Test
        @DisplayName("blank is an empty selection and rubbish is null")
        void blankAndRubbish() {
            var blank = ISO.parse("   ", DateSelection.Mode.SINGLE);
            assertNotNull(blank);
            assertTrue(blank.isEmpty());

            assertNull(ISO.parse("not a date", DateSelection.Mode.SINGLE));
        }

        @Test
        @DisplayName("a half-typed date is not a date yet")
        void halfTyped() {
            assertNull(ISO.parse("2026-09-", DateSelection.Mode.SINGLE));
        }

        @Test
        @DisplayName("nothing chosen is written as nothing")
        void empty() {
            assertEquals("", ISO.format(DateSelection.NONE));
        }
    }

    @Nested
    @DisplayName("a range")
    class Range {

        @Test
        @DisplayName("is one string with an en dash in it")
        void written() {
            var range = DateSelection.range(day(8), day(21));

            assertEquals("2026-09-08 – 2026-09-21", ISO.format(range));
        }

        @Test
        @DisplayName("a custom separator round-trips alongside the usual typed spellings")
        void customSeparator() {
            var range = DateSelection.range(day(8), day(21));
            for (var separator : List.of(" / ", "..", "-")) {
                var format = new DateFormat(DateTimeFormatter.ISO_LOCAL_DATE, separator);
                assertEquals(range, format.parse(format.format(range), DateSelection.Mode.RANGE), separator);
                assertEquals(range, format.parse(ISO.format(range), DateSelection.Mode.RANGE));
                assertEquals(range, format.parse("2026-09-08 to 2026-09-21", DateSelection.Mode.RANGE));
                assertNull(format.parse("2026-09-08 extra" + separator + "2026-09-21", DateSelection.Mode.RANGE));
                assertEquals(DateSelection.range(day(8), null), format.parse("2026-09-08", DateSelection.Mode.RANGE));
            }
        }

        @Test
        @DisplayName("a range needs a nonempty separator")
        void emptySeparator() {
            assertThrows(IllegalArgumentException.class, () -> new DateFormat(DateTimeFormatter.ISO_LOCAL_DATE, ""));
        }

        /// Parsing is looser than formatting on purpose: a plain hyphen is what a
        /// keyboard has.
        @Test
        @DisplayName("and reads back a hyphen as well as a dash")
        void read() {
            for (var typed :
                    new String[] {"2026-09-08 – 2026-09-21", "2026-09-08 - 2026-09-21", "2026-09-08 to 2026-09-21"}) {
                var range = ISO.parse(typed, DateSelection.Mode.RANGE);
                assertNotNull(range, typed + " did not parse");
                assertEquals(day(8), range.first(), typed);
                assertEquals(day(21), range.last(), typed);
            }
        }

        /// The state between the two presses in the grid. Refusing it would make
        /// the first half of a typed range vanish.
        @Test
        @DisplayName("one date in a range field is a range half chosen")
        void halfChosen() {
            var half = ISO.parse("2026-09-08", DateSelection.Mode.RANGE);

            assertNotNull(half);
            assertEquals(day(8), half.first());
            assertNull(half.last());
        }

        @Test
        @DisplayName("a single ISO date is not mistaken for a range")
        void notSplitOnItsOwnHyphens() {
            var one = ISO.parse("2026-09-08", DateSelection.Mode.RANGE);

            assertNotNull(one);
            assertEquals(1, one.dates().size());
        }

        @Test
        @DisplayName("a range typed backwards is the same range")
        void backwards() {
            var range = ISO.parse("2026-09-21 – 2026-09-08", DateSelection.Mode.RANGE);

            assertNotNull(range);
            assertEquals(day(8), range.first());
            assertEquals(day(21), range.last());
        }
    }

    @Nested
    @DisplayName("the default")
    class LocaleDefault {

        @Test
        @DisplayName("keeps the locale's order and separators")
        void shortForm() {
            var uk = DateFormat.of(Locale.UK);
            var expected = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
                    .withLocale(Locale.UK)
                    .format(day(14));

            assertEquals(expected, uk.format(day(14)));
            assertEquals(day(14), uk.parse(expected, DateSelection.Mode.SINGLE).first());
        }

        @Test
        @DisplayName("years a century apart survive a round trip in a two-digit locale")
        void fullYear() {
            var us = DateFormat.of(Locale.US);
            var range = DateSelection.range(LocalDate.of(1999, 1, 1), LocalDate.of(2099, 1, 1));
            assertEquals("1/1/1999 – 1/1/2099", us.format(range));
            assertEquals(range, us.parse(us.format(range), DateSelection.Mode.RANGE));
            assertNull(us.parse("1/1/99", DateSelection.Mode.SINGLE));
        }

        @Test
        @DisplayName("only real days commit under the default resolver")
        void strictDays() {
            var us = DateFormat.of(Locale.US);
            assertNull(us.parse("2/31/26", DateSelection.Mode.SINGLE));
            assertNull(us.parse("2/31/2026", DateSelection.Mode.SINGLE));
            assertNull(us.parse("2/29/1900", DateSelection.Mode.SINGLE));
            assertEquals(DateSelection.of(LocalDate.of(2000, 2, 29)), us.parse("2/29/2000", DateSelection.Mode.SINGLE));
        }
    }

    @Test
    @DisplayName("a supplied formatter keeps its own year and day resolution")
    void customResolver() {
        var custom = DateFormat.of(DateTimeFormatter.ofPattern("M/d/yy", Locale.US));
        assertEquals(DateSelection.of(LocalDate.of(2026, 2, 28)), custom.parse("2/31/26", DateSelection.Mode.SINGLE));
    }
}
