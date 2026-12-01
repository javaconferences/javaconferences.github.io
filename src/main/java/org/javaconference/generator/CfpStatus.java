package org.javaconference.generator;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Open/closed state of a call for papers, derived from its dates at build time so the data files never
 * need a status flag (and no job has to rewrite them when a deadline passes).
 */
enum CfpStatus {
    /** No call for papers to act on: nothing recorded, a remark only, or not opened yet. */
    NONE("-"),
    OPEN("open"),
    /** Open, closing within {@link #SOON_DAYS} days. */
    SOON("soon"),
    CLOSED("closed");

    static final long SOON_DAYS = 30;

    private final String attribute;

    CfpStatus(final String attribute) {
        this.attribute = attribute;
    }

    /** Value of the {@code data-cfp} row attribute used by the page filters. */
    String attribute() {
        return attribute;
    }

    boolean isOpen() {
        return this == OPEN || this == SOON;
    }

    static CfpStatus of(final Conference conference, final LocalDate today) {
        final var cfp = conference.cfp();
        if (cfp == null) {
            return NONE;
        }
        final var opens = date(cfp.startDate());
        if (opens != null && opens.isAfter(today)) {
            return NONE; // announced but not open yet
        }
        final var closes = date(cfp.endDate());
        if (closes != null) {
            if (closes.isBefore(today)) {
                return CLOSED;
            }
            return ChronoUnit.DAYS.between(today, closes) <= SOON_DAYS ? SOON : OPEN;
        }
        if (cfp.link() == null || cfp.link().isBlank()) {
            return NONE;
        }
        // A submission page without a deadline: open until the edition itself is over.
        return ConferenceDates.last(conference.startDate(), conference.endDate()).isBefore(today) ? CLOSED : OPEN;
    }

    private static LocalDate date(final String value) {
        return value == null || value.isBlank() ? null : ConferenceDates.parse(value, false);
    }
}
