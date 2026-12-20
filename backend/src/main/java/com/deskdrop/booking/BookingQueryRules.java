package com.deskdrop.booking;

import java.time.Instant;
import java.util.Locale;

/** Reusable optional status/upcoming filters for booking list endpoints. */
public final class BookingQueryRules {
    private BookingQueryRules() {}

    public static boolean matches(Booking booking, String requestedStatus, boolean upcoming, Instant now) {
        if (booking == null) return false;
        if (requestedStatus != null && !requestedStatus.isBlank()
                && !requestedStatus.toUpperCase(Locale.ROOT).equals(booking.getStatus())) return false;
        return !upcoming || (booking.getEndTime() != null && booking.getEndTime().isAfter(now));
    }
}
