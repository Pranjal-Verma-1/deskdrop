package com.deskdrop.tenant;

import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMember;

public record TenantContext(Organization organization, OrganizationMember membership, boolean admin) {
    public String organizationId() { return organization.getId(); }
    public boolean owner() { return membership != null && "OWNER".equals(membership.getRole()); }
}
