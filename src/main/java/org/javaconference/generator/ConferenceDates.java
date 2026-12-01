package org.javaconference.generator;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Date helpers for the ISO dates stored in the data files: parsing, validation and the
 * human-readable form shown on the site ({@code 21-26 January 2027}).
 *
 * <p>A start date is either a full {@code yyyy-MM-dd} or a month-only {@code yyyy-MM}
 * (for editions whose exact days are not announced yet).
 */
final class ConferenceDates {
    private static final Pattern MONTH_ONLY = Pattern.compile("\\d{4}-\\d{2}");

    private ConferenceDates() {
    }

    /** Parses {@code yyyy-MM-dd}, or {@code yyyy-MM} (first day of the month when {@code monthAllowed}). */
    static LocalDate parse(final String value, final boolean monthAllowed) {
        try {
            if (monthAllowed && MONTH_ONLY.matcher(value).matches()) {
                return YearMonth.parse(value).atDay(1);
            }
            return LocalDate.parse(value);
        } catch (final DateTimeParseException e) {
            throw new IllegalArgumentException("'" + value + "' is not a valid date, expected " +
                    (monthAllowed ? "yyyy-MM-dd or yyyy-MM" : "yyyy-MM-dd"), e);
        }
    }

    static boolean isMonthOnly(final String start) {
        return start != null && MONTH_ONLY.matcher(start).matches();
    }

    /** First day of the edition. */
    static LocalDate first(final String start) {
        return parse(start, true);
    }

    /**
     * Last day of the edition: the end date, else the start date. A month-only value (the API reports
     * {@code 2023-08} as end date of a month-only edition) stands for the last day of that month.
     */
    static LocalDate last(final String start, final String end) {
        if (end != null && !end.isBlank()) {
            return isMonthOnly(end) ? YearMonth.parse(end).atEndOfMonth() : parse(end, false);
        }
        return isMonthOnly(start) ? YearMonth.parse(start).atEndOfMonth() : parse(start, false);
    }

    /** ISO key that sorts chronologically, {@code yyyy-MM-dd} even for month-only editions. */
    static String sortKey(final String start) {
        return first(start).toString();
    }

    /**
     * English display text: {@code 8 February 2027}, {@code 21-26 January 2027},
     * {@code 31 March - 1 April 2027}, {@code 30 December 2026 - 2 January 2027} or {@code August 2023}.
     */
    static String display(final String start, final String end) {
        final var from = first(start);
        if (isMonthOnly(start)) {
            return month(from) + " " + from.getYear();
        }
        final var to = last(start, end);
        if (to.equals(from)) {
            return from.getDayOfMonth() + " " + month(from) + " " + from.getYear();
        }
        if (from.getYear() != to.getYear()) {
            return from.getDayOfMonth() + " " + month(from) + " " + from.getYear() + " - " +
                    to.getDayOfMonth() + " " + month(to) + " " + to.getYear();
        }
        if (from.getMonth() != to.getMonth()) {
            return from.getDayOfMonth() + " " + month(from) + " - " + to.getDayOfMonth() + " " + month(to) + " " + to.getYear();
        }
        return from.getDayOfMonth() + "-" + to.getDayOfMonth() + " " + month(from) + " " + from.getYear();
    }

    /** Display form of a single date, e.g. {@code 1 June 2027}. */
    static String displayDay(final LocalDate date) {
        return date.getDayOfMonth() + " " + month(date) + " " + date.getYear();
    }

    private static String month(final LocalDate date) {
        return date.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }
}
