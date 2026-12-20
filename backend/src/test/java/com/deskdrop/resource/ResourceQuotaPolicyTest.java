package com.deskdrop.resource;

import com.deskdrop.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class ResourceQuotaPolicyTest {
    @Test
    void allowsAddingResourceBelowLimit() {
        assertDoesNotThrow(() -> ResourceQuotaPolicy.ensureCanAdd(9));
    }

    @Test
    void rejectsAddOrReactivationAtLimit() {
        ApiException error = assertThrows(ApiException.class,
                () -> ResourceQuotaPolicy.ensureCanAdd(10));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("RESOURCE_LIMIT_EXCEEDED", error.getCode());
    }
}
