package dev.goldberry.widgets.form.timepicker;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/// What a [TimePicker]'s field says, and what it makes of what was typed into it.
///
/// One [DateTimeFormatter] writes and reads the field. The default uses
/// the locale's short time for hours and minutes and `HH:mm:ss` for
/// [TimePrecision#SECONDS]. Both reject invalid times. A supplied formatter
/// keeps its own resolution rules.
///
/// Read more: [Fields and forms](https://goldberry.dev/docs/components/forms.html#time-picker).
///
/// @param formatter how a time is written and read
public record TimeFormat(DateTimeFormatter formatter) {

    /// The pattern used when there is a seconds column — see the class note.
    private static final String WITH_SECONDS = "HH:mm:ss";

    public TimeFormat {
        Objects.requireNonNull(formatter, "formatter");
    }

    /// The default, for a picker at `precision`.
    public static TimeFormat of(Locale locale, TimePrecision precision) {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(precision, "precision");
        var formatter = precision.hasSeconds()
                ? DateTimeFormatter.ofPattern(WITH_SECONDS, locale)
                : DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale);
        return of(formatter.withResolverStyle(ResolverStyle.STRICT));
    }

    /// An application's own formatter, for both directions.
    public static TimeFormat of(DateTimeFormatter formatter) {
        return new TimeFormat(formatter);
    }

    /// What the field shows for `time` — empty when nothing is chosen.
    public String format(@Nullable LocalTime time) {
        return time == null ? "" : formatter.format(time);
    }

    /// What `text` means, or **null when it means nothing**.
    ///
    /// `DateFormat`'s three answers, unchanged, and for its reason: blank is an
    /// empty value and rubbish is null, because the field acts differently on
    /// each — an empty field clears the value and a half-typed one leaves the last
    /// good one alone. The two are told apart by the caller, which reads a null
    /// as "not yet" and an empty [java.util.Optional] as "cleared".
    ///
    /// @return the time, or null when the text is neither blank nor a time
    public @Nullable LocalTime parse(String text) {
        Objects.requireNonNull(text, "text");
        var trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return LocalTime.parse(trimmed, formatter);
        } catch (DateTimeParseException refused) {
            // Not logged, for `DateFormat`'s reason: a half-typed time fails on
            // every keystroke and a field that warned about each would fill a log
            // with the user typing.
            return null;
        }
    }

    /// Whether `text` is blank, which is the answer that means "cleared" rather
    /// than "not a time yet".
    public static boolean isBlank(String text) {
        return text.trim().isEmpty();
    }
}
