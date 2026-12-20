package com.deskdrop.booking;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Pure booking filters used by admin dashboard analytics. */
public final class BookingAnalyticsRules {
    private BookingAnalyticsRules() {}

    public static boolean isUpcoming(Booking booking, Instant now) {
        return booking != null
                && booking.getStartTime() != null
                && booking.getStartTime().isAfter(now)
                && ("CONFIRMED".equals(booking.getStatus()) || "ACTIVE".equals(booking.getStatus()));
    }

    public static boolean shouldMarkResourceAvailableAfterGhostRelease(String currentResourceStatus,
                                                                        boolean anotherActiveBookingExists) {
        return "IN_USE".equals(currentResourceStatus) && !anotherActiveBookingExists;
    }

    /** True when a booking overlaps any instant in the given organization-local calendar day. */
    public static boolean overlapsDay(Booking booking, LocalDate day, ZoneId zone) {
        if (booking == null || booking.getStartTime() == null || booking.getEndTime() == null) return false;
        Instant dayStart = day.atStartOfDay(zone).toInstant();
        Instant nextDayStart = day.plusDays(1).atStartOfDay(zone).toInstant();
        return booking.getStartTime().isBefore(nextDayStart)
                && booking.getEndTime().isAfter(dayStart);
    }
}
