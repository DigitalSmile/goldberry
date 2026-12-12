package dev.goldberry.widgets.form.datepicker;

import java.text.ParsePosition;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import dev.goldberry.widgets.panel.calendar.DateSelection;

/// What a [DatePicker]'s field says, and what it makes of what was typed into it.
///
/// One [DateTimeFormatter] writes and reads the field. The default keeps the
/// locale's short date order and separators, requires a full year and rejects
/// impossible dates. A supplied formatter keeps its own resolution rules.
///
/// A range uses [#RANGE_SEPARATOR] by default. The parser tries the configured
/// separator first, then accepts the usual dash and `to` spellings as well.
///
/// Read more: [Fields and forms](https://goldberry.dev/docs/components/forms.html#date-picker).
///
/// @param formatter how a single date is written and read
/// @param separator nonempty literal text joining the dates of a range
public record DateFormat(DateTimeFormatter formatter, String separator) {

    /// What a range is written with — see the class note.
    public static final String RANGE_SEPARATOR = " – ";

    /// @throws IllegalArgumentException if the separator is empty
    public DateFormat {
        Objects.requireNonNull(formatter, "formatter");
        Objects.requireNonNull(separator, "separator");
        if (separator.isEmpty()) {
            throw new IllegalArgumentException("a date range needs a nonempty separator");
        }
    }

    /// The locale's short date with a full ISO year, so reopening the grid
    /// preserves the century.
    public static DateFormat of(Locale locale) {
        Objects.requireNonNull(locale, "locale");
        var pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale);
        // A strict year-of-era (y) cannot resolve a date without an era.
        return of(DateTimeFormatter.ofPattern(pattern.replaceFirst("y+", "uuuu"), locale)
                .withResolverStyle(ResolverStyle.STRICT));
    }

    /// An application's own formatter, for both directions.
    public static DateFormat of(DateTimeFormatter formatter) {
        return new DateFormat(formatter, RANGE_SEPARATOR);
    }

    /// What the field shows for `selection` — empty when nothing is chosen.
    public String format(DateSelection selection) {
        var start = selection.first();
        if (start == null) {
            return "";
        }
        var end = selection.last();
        return end == null ? format(start) : format(start) + separator + format(end);
    }

    /// One date, written.
    public String format(LocalDate date) {
        return formatter.format(date);
    }

    /// What `text` means, in `mode` — or **null when it means nothing**.
    ///
    /// Null rather than an exception or an empty selection, because the three
    /// answers are genuinely different and the field acts differently on each: a
    /// parse that failed leaves the last committed value alone, and an *empty*
    /// field clears it. Blank is therefore an empty selection and rubbish is
    /// null.
    public @Nullable DateSelection parse(String text, DateSelection.Mode mode) {
        Objects.requireNonNull(text, "text");
        var trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return DateSelection.empty(mode);
        }
        if (mode != DateSelection.Mode.RANGE) {
            var date = parseDate(trimmed);
            return date == null ? null : new DateSelection(mode, List.of(date));
        }
        // The separator may also occur inside a date, as in an ISO date joined with a hyphen.
        var cursor = new ParsePosition(0);
        LocalDate start;
        try {
            start = LocalDate.from(formatter.parse(trimmed, cursor));
        } catch (DateTimeException refused) {
            return null;
        }
        if (cursor.getIndex() == trimmed.length()) {
            return DateSelection.range(start, null);
        }
        var rest = trimmed.substring(cursor.getIndex());
        for (var candidate : List.of(separator, " - ", "–", " to ")) {
            var at = rest.indexOf(candidate);
            if (at < 0 || !rest.substring(0, at).isBlank()) {
                continue;
            }
            var end = parseDate(rest.substring(at + candidate.length()).trim());
            if (end != null) {
                return DateSelection.range(start, end);
            }
        }
        return null;
    }

    private @Nullable LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text, formatter);
        } catch (DateTimeParseException refused) {
            // Not logged. A half-typed date fails to parse on every keystroke,
            // and a field that warned about each would fill a log with the user
            // typing.
            return null;
        }
    }
}
