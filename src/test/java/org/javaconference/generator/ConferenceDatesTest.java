package org.javaconference.generator;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConferenceDatesTest {
    @Test
    void displaysSingleDay() {
        assertEquals("10 February 2026", ConferenceDates.display("2026-02-10", null));
        assertEquals("10 February 2026", ConferenceDates.display("2026-02-10", "2026-02-10"));
    }

    @Test
    void displaysRangeInOneMonth() {
        assertEquals("22-27 January 2026", ConferenceDates.display("2026-01-22", "2026-01-27"));
    }

    @Test
    void displaysRangeAcrossMonthsAndYears() {
        assertEquals("31 January - 1 February 2026", ConferenceDates.display("2026-01-31", "2026-02-01"));
        assertEquals("30 December 2026 - 2 January 2027", ConferenceDates.display("2026-12-30", "2027-01-02"));
    }

    @Test
    void displaysMonthOnly() {
        assertEquals("August 2023", ConferenceDates.display("2023-08", null));
    }

    @Test
    void sortKeyIsAlwaysAFullIsoDate() {
        assertEquals("2026-01-22", ConferenceDates.sortKey("2026-01-22"));
        assertEquals("2023-08-01", ConferenceDates.sortKey("2023-08"));
    }

    @Test
    void lastDayDefaultsToStartOrEndOfMonth() {
        assertEquals(LocalDate.of(2026, 2, 10), ConferenceDates.last("2026-02-10", null));
        assertEquals(LocalDate.of(2026, 2, 12), ConferenceDates.last("2026-02-10", "2026-02-12"));
        assertEquals(LocalDate.of(2023, 8, 31), ConferenceDates.last("2023-08", null));
    }

    @Test
    void monthOnlyIsDetected() {
        assertTrue(ConferenceDates.isMonthOnly("2023-08"));
        assertFalse(ConferenceDates.isMonthOnly("2023-08-01"));
    }

    @Test
    void rejectsInvalidDates() {
        assertThrows(IllegalArgumentException.class, () -> ConferenceDates.parse("2026-02-30", true));
        assertThrows(IllegalArgumentException.class, () -> ConferenceDates.parse("10 February 2026", true));
        assertThrows(IllegalArgumentException.class, () -> ConferenceDates.parse("2026-02", false));
    }
}
