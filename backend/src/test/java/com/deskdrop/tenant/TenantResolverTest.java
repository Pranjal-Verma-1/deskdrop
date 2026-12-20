package com.deskdrop.tenant;

import com.deskdrop.api.ApiException;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.DeskDropPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class TenantResolverTest {
    @Test void strictTenancyDoesNotJoinUsersWithoutMembership() {
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        OrganizationMemberRepository memberships = mock(OrganizationMemberRepository.class);
        TenantResolver resolver = new TenantResolver(organizations, memberships);
        ReflectionTestUtils.setField(resolver, "legacyWorkspaceAutoJoin", false);

        assertThrows(ApiException.class, () -> resolver.resolve(
                new DeskDropPrincipal("new-user", "new@example.test", "EMPLOYEE"), null, false));

        verify(memberships).findByUserIdOrderByCreatedAtAsc("new-user");
        verifyNoMoreInteractions(memberships);
        verifyNoInteractions(organizations);
    }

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
