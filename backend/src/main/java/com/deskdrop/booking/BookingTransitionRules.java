package com.deskdrop.booking;

/** Pure booking lifecycle predicates shared by API validation and regression tests. */
public final class BookingTransitionRules {
    private BookingTransitionRules() {}
    public static boolean canCheckIn(String currentStatus) { return "CONFIRMED".equals(currentStatus); }
    public static boolean canAutoRelease(String currentStatus) { return "CONFIRMED".equals(currentStatus); }
}
