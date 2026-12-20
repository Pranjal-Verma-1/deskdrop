package com.deskdrop.tenant;

import com.deskdrop.api.ApiException;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMember;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.DeskDropPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TenantResolver {
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;

    @Value("${app.legacy-workspace-auto-join:true}")
    private boolean legacyWorkspaceAutoJoin = true;

    public TenantResolver(OrganizationRepository organizations, OrganizationMemberRepository memberships) {
        this.organizations = organizations;
        this.memberships = memberships;
    }

    public TenantContext resolve(DeskDropPrincipal principal, String tenantHint, boolean write) {
        Organization org = null;
        OrganizationMember membership = null;

        if (tenantHint != null && !tenantHint.isBlank()) {
            String hint = tenantHint.trim();
            if (hint.matches("[a-fA-F0-9]{24}")) org = organizations.findById(hint).orElse(null);
            if (org == null) org = organizations.findBySlugIgnoreCase(hint).orElse(null);
            if (org == null) throw ApiException.notFound("Specified organization not found");
            if (principal != null) {
                membership = memberships.findByOrganizationIdAndUserId(org.getId(), principal.id()).orElse(null);
                if (membership == null && !"ADMIN".equals(principal.role())) {
                    throw ApiException.forbidden("Access denied: You are not an authorized member of this organization");
                }
            }
        } else if (principal != null) {
            List<OrganizationMember> userMemberships = memberships.findByUserIdOrderByCreatedAtAsc(principal.id());
            for (OrganizationMember candidate : userMemberships) {
                Organization candidateOrg = organizations.findById(candidate.getOrganizationId()).orElse(null);
                if (candidateOrg != null && "ACTIVE".equals(candidateOrg.getStatus())) {
                    membership = candidate;
                    org = candidateOrg;
                    break;
                }
            }
            if (org == null && legacyWorkspaceAutoJoin) {
                org = getDefaultOrganization();
                if (org != null) {
                    // Node's tenant middleware links legacy users to the default workspace.
                    // Mirror that behavior so migrated accounts retain the same access model.
                    membership = ensureDefaultMembership(org.getId(), principal);
                }
            }
        } else if (legacyWorkspaceAutoJoin) {
            org = getDefaultOrganization();
        }

        if (org == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "No active organization found. Please create an organization or specify x-organization-id.");
        }

        boolean platformAdmin = principal != null && "ADMIN".equals(principal.role());
        if (principal != null && membership == null && !platformAdmin && tenantHint != null) {
            throw ApiException.forbidden("Access denied: You are not an authorized member of this organization");
        }
        boolean isAdmin = platformAdmin || (membership != null &&
                List.of("OWNER", "ADMIN").contains(membership.getRole()));

        if (write && "SUSPENDED".equals(org.getStatus())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_SUSPENDED",
                    "This organization is suspended. Write operations are disabled.");
        }
        return new TenantContext(org, membership, isAdmin);
    }


    private OrganizationMember ensureDefaultMembership(String organizationId, DeskDropPrincipal principal) {
        return memberships.findByOrganizationIdAndUserId(organizationId, principal.id()).orElseGet(() -> {
            OrganizationMember member = new OrganizationMember();
            member.setOrganizationId(organizationId);
            member.setUserId(principal.id());
            member.setRole("ADMIN".equals(principal.role()) ? "ADMIN" : "MEMBER");
            try {
                return memberships.save(member);
            } catch (DuplicateKeyException race) {
                // Another concurrent request may have created this user's default membership.
                return memberships.findByOrganizationIdAndUserId(organizationId, principal.id())
                        .orElseThrow(() -> race);
            }
        });
    }

    public Organization getDefaultOrganization() {
        return organizations.findFirstBySlugAndStatus("deskdrop-hq", "ACTIVE")
                .or(() -> organizations.findFirstByStatusOrderByCreatedAtAsc("ACTIVE"))
                .orElse(null);
    }

    public static String slugify(String text) {
        return text == null ? "" : text.toLowerCase().trim().replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
    }
}
