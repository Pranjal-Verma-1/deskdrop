package com.deskdrop.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class MongoIdsTest {
    @Test
    void acceptsValidObjectId() {
        String id = "507f1f77bcf86cd799439011";
        assertEquals(id, MongoIds.requireValid(id, "booking"));
    }

    @Test
    void rejectsMalformedIdAsBadRequest() {
        ApiException error = assertThrows(ApiException.class,
                () -> MongoIds.requireValid("not-an-object-id", "booking"));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Invalid booking ID format", error.getMessage());
    }
}
