package org.javaconference.generator;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CfpStatusTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private static Conference conference(final String start, final String end, final String link, final String opens,
                                         final String closes, final String note) {
        return new Conference("Test", "https://example.org", "Somewhere, Land", new Coordinate(1, 1, "Land", "xx"),
                false, "-", start, end, new Conference.CfP(link, opens, closes, note));
    }

    @Test
    void noCfpIsNone() {
        final var c = new Conference("Test", "https://example.org", "x", null, false, "-", "2027-05-01", "2027-05-01", null);
        assertEquals(CfpStatus.NONE, CfpStatus.of(c, TODAY));
    }

    @Test
    void remarkOnlyIsNone() {
        assertEquals(CfpStatus.NONE, CfpStatus.of(conference("2027-05-01", "2027-05-01", "", "", "", "Unconference, no CFP"), TODAY));
    }

    @Test
    void deadlineInThePastIsClosed() {
        assertEquals(CfpStatus.CLOSED, CfpStatus.of(conference("2027-05-01", "2027-05-01", "https://cfp", "", "2026-11-30", ""), TODAY));
    }

    @Test
    void deadlineTodayIsStillOpenAndClosingSoon() {
        assertEquals(CfpStatus.SOON, CfpStatus.of(conference("2027-05-01", "2027-05-01", "https://cfp", "", "2026-12-01", ""), TODAY));
    }

    @Test
    void deadlineWithinThirtyDaysIsSoon() {
        assertEquals(CfpStatus.SOON, CfpStatus.of(conference("2027-05-01", "2027-05-01", "https://cfp", "", "2026-12-31", ""), TODAY));
        assertEquals(CfpStatus.OPEN, CfpStatus.of(conference("2027-05-01", "2027-05-01", "https://cfp", "", "2027-01-01", ""), TODAY));
    }

    @Test
    void notOpenedYetIsNone() {
        assertEquals(CfpStatus.NONE, CfpStatus.of(conference("2027-10-04", "2027-10-08", "", "2027-06-01", "", ""), TODAY));
    }

    @Test
    void linkWithoutDeadlineIsOpenUntilTheEditionIsOver() {
        assertEquals(CfpStatus.OPEN, CfpStatus.of(conference("2027-05-01", "2027-05-02", "https://cfp", "", "", ""), TODAY));
        assertEquals(CfpStatus.CLOSED, CfpStatus.of(conference("2026-05-01", "2026-05-02", "https://cfp", "", "", ""), TODAY));
        assertEquals(CfpStatus.OPEN, CfpStatus.of(conference("2026-12", "2026-12", "https://cfp", "", "", ""), TODAY));
    }

    @Test
    void openStates() {
        assertEquals(true, CfpStatus.OPEN.isOpen());
        assertEquals(true, CfpStatus.SOON.isOpen());
        assertEquals(false, CfpStatus.CLOSED.isOpen());
        assertEquals(false, CfpStatus.NONE.isOpen());
    }
}
