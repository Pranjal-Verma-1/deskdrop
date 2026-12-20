package com.deskdrop.booking;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BookingTransitionRulesTest {
    @Test void checkInOnlyStartsFromConfirmed() {
        assertTrue(BookingTransitionRules.canCheckIn("CONFIRMED"));
        assertFalse(BookingTransitionRules.canCheckIn("ACTIVE"));
        assertFalse(BookingTransitionRules.canCheckIn("AUTO_RELEASED"));
        assertFalse(BookingTransitionRules.canCheckIn("CANCELLED"));
    }
    @Test void autoReleaseOnlyStartsFromConfirmed() {
        assertTrue(BookingTransitionRules.canAutoRelease("CONFIRMED"));
        assertFalse(BookingTransitionRules.canAutoRelease("ACTIVE"));
        assertFalse(BookingTransitionRules.canAutoRelease("COMPLETED"));
    }
}
