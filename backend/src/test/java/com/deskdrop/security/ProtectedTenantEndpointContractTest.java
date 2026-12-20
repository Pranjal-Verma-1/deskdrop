package com.deskdrop.security;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Guards the authorization matcher contract against accidentally making tenant endpoints public. */
class ProtectedTenantEndpointContractTest {
    @Test void resourceAndAvailabilityEndpointsAreNotListedAsPublicMatchers() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/deskdrop/security/SecurityConfig.java"));
        assertFalse(source.contains("\"/api/resources\""));
        assertFalse(source.contains("\"/api/resources/**\""));
        assertFalse(source.contains("\"/api/bookings/availability\""));
        assertTrue(source.contains(".requestMatchers(HttpMethod.GET, \"/api/invitations/verify\").permitAll()"));
        assertTrue(source.contains(".anyRequest().authenticated()"));
    }
}
