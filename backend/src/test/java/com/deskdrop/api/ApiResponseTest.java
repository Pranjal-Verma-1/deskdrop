package com.deskdrop.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApiResponseTest {
    @Test void wrapsDataInFrontendContractEnvelope() {
        var response = ApiResponse.ok("created", ApiResponse.map("_id", "abc123"));
        assertEquals(Boolean.TRUE, response.get("success"));
        assertEquals("created", response.get("message"));
        assertEquals("abc123", ((java.util.Map<?, ?>) response.get("data")).get("_id"));
    }
}
