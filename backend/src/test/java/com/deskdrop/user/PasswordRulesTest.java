package com.deskdrop.user;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PasswordRulesTest {
    @Test void acceptsPasswordMeetingEveryRule() {
        assertTrue(PasswordRules.errors("DeskDrop#2026").isEmpty());
    }

    @Test void reportsEachMissingRequirement() {
        assertEquals(4, PasswordRules.errors("short").size());
    }

    @Test void exposesFrontendCompatibleCriteriaNames() {
        var criteria = PasswordRules.check("Aa1!");
        assertEquals(Boolean.FALSE, criteria.get("minLength"));
        assertEquals(Boolean.TRUE, criteria.get("hasUpper"));
        assertEquals(Boolean.TRUE, criteria.get("hasLower"));
        assertEquals(Boolean.TRUE, criteria.get("hasNumber"));
        assertEquals(Boolean.TRUE, criteria.get("hasSpecial"));
    }
}
