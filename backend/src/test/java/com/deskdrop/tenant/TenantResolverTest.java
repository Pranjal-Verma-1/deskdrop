package com.deskdrop.tenant;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TenantResolverTest {
    @Test void slugifiesOrganizationNames() {
        assertEquals("deskdrop-technologies", TenantResolver.slugify("  DeskDrop Technologies  "));
    }

    @Test void stripsLeadingAndTrailingSeparators() {
        assertEquals("alpha-beta", TenantResolver.slugify(" --Alpha / Beta-- "));
    }

    @Test void handlesNullInput() {
        assertEquals("", TenantResolver.slugify(null));
    }
}
