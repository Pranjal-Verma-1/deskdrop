package com.deskdrop.booking;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class BookingAnalyticsRulesTest {
    @Test
    void upcomingListIncludesOnlyFutureConfirmedOrActiveBookings() {
        Instant now = Instant.parse("2026-11-09T10:00:00Z");
        Booking confirmed = booking("CONFIRMED", "2026-11-10T10:00:00Z", "2026-11-10T11:00:00Z");
        Booking active = booking("ACTIVE", "2026-11-10T12:00:00Z", "2026-11-10T13:00:00Z");
        Booking cancelled = booking("CANCELLED", "2026-11-10T14:00:00Z", "2026-11-10T15:00:00Z");
        Booking autoReleased = booking("AUTO_RELEASED", "2026-11-10T16:00:00Z", "2026-11-10T17:00:00Z");
        Booking alreadyStarted = booking("CONFIRMED", "2026-11-09T09:00:00Z", "2026-11-09T11:00:00Z");

        assertTrue(BookingAnalyticsRules.isUpcoming(confirmed, now));
        assertTrue(BookingAnalyticsRules.isUpcoming(active, now));
        assertFalse(BookingAnalyticsRules.isUpcoming(cancelled, now));
        assertFalse(BookingAnalyticsRules.isUpcoming(autoReleased, now));
        assertFalse(BookingAnalyticsRules.isUpcoming(alreadyStarted, now));
    }

    @Test
    void calendarDayIncludesBookingThatStartsOnPreviousDateAndCrossesMidnight() {
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        LocalDate today = LocalDate.of(2026, 11, 9);
        Instant start = today.minusDays(1).atTime(23, 30).atZone(zone).toInstant();
        Instant end = today.atTime(1, 30).atZone(zone).toInstant();
        Booking overnight = booking("COMPLETED", start, end);

        assertTrue(BookingAnalyticsRules.overlapsDay(overnight, today, zone));
    }

    @Test
    void calendarDayExcludesBookingThatEndedBeforeDayStarted() {
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        LocalDate today = LocalDate.of(2026, 11, 9);
        Booking yesterday = booking("COMPLETED", "2026-11-08T05:00:00Z", "2026-11-08T06:00:00Z");

        assertFalse(BookingAnalyticsRules.overlapsDay(yesterday, today, zone));
    }

    @Test
    void calendarDayExcludesBookingEndingExactlyWhenDayStarts() {
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        LocalDate today = LocalDate.of(2026, 11, 9);
        Instant dayStart = today.atStartOfDay(zone).toInstant();
        Booking endsAtBoundary = booking("COMPLETED", dayStart.minusSeconds(3600), dayStart);

        assertFalse(BookingAnalyticsRules.overlapsDay(endsAtBoundary, today, zone));
    }



    @Test
    void resourceBookingQueryCanReturnHistoricalStatusWhenStatusFilterIsExplicit() {
        Instant now = Instant.parse("2026-11-09T10:00:00Z");
        Booking completed = booking("COMPLETED", "2026-11-08T10:00:00Z", "2026-11-08T11:00:00Z");

        assertTrue(BookingQueryRules.matches(completed, "COMPLETED", false, now));
        assertFalse(BookingQueryRules.matches(completed, "CONFIRMED", false, now));
        assertFalse(BookingQueryRules.matches(completed, "COMPLETED", true, now));
    }

    @Test
    void ghostReleaseDoesNotMarkResourceAvailableWhileAnotherBookingIsActive() {
        assertFalse(BookingAnalyticsRules.shouldMarkResourceAvailableAfterGhostRelease("IN_USE", true));
        assertTrue(BookingAnalyticsRules.shouldMarkResourceAvailableAfterGhostRelease("IN_USE", false));
        assertFalse(BookingAnalyticsRules.shouldMarkResourceAvailableAfterGhostRelease("MAINTENANCE", false));
    }

    private static Booking booking(String status, String start, String end) {
        return booking(status, Instant.parse(start), Instant.parse(end));
    }

    private static Booking booking(String status, Instant start, Instant end) {
        Booking booking = new Booking();
        booking.setStatus(status);
        booking.setStartTime(start);
        booking.setEndTime(end);
        return booking;
    }
}
