package com.deskdrop.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    @Test void generatedTokenRoundTripsUserClaims() {
        JwtService jwt = new JwtService("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", 60_000);
        String token = jwt.generate("507f1f77bcf86cd799439011", "EMPLOYEE");
        String header = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[0]), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(header.contains("\"alg\":\"HS256\""));
        assertEquals("507f1f77bcf86cd799439011", jwt.userId(token));
        assertEquals("EMPLOYEE", jwt.parse(token).get("role", String.class));
    }
}
