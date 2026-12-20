package com.deskdrop.booking;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtomicBookingTransitionContractTest {
    @Test void checkInAndGhostSweepUseConditionalMongoTransitions() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/deskdrop/booking/BookingController.java"));
        assertTrue(source.contains("mongo.findAndModify(transitionQuery, transition"));
        assertTrue(source.contains("Criteria.where(\"status\").is(\"CONFIRMED\")"));
        assertTrue(source.contains("mongo.findAndModify(releaseQuery"));
        assertTrue(source.contains("if (booking == null) continue"));
    }
}
