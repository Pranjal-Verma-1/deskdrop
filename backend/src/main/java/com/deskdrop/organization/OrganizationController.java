package com.deskdrop.organization;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.resource.OrganizationQuotaLock;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import com.deskdrop.user.User;
import com.deskdrop.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;
    private final UserRepository users;
    private final TenantResolver tenants;
    private final OrganizationQuotaLock quotaLocks;

    public OrganizationController(OrganizationRepository organizations, OrganizationMemberRepository memberships,
                                  UserRepository users, TenantResolver tenants, OrganizationQuotaLock quotaLocks) {
        this.organizations = organizations; this.memberships = memberships; this.users = users; this.tenants = tenants; this.quotaLocks = quotaLocks;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal DeskDropPrincipal principal,
                                                       @RequestBody Map<String, Object> body) {
        String name = text(body, "name");
        if (name == null || name.isBlank()) throw ApiException.badRequest("Organization name is required");
        Organization org = new Organization();
        org.setName(name.trim());
        String slug = TenantResolver.slugify(text(body, "slug") == null ? name : text(body, "slug"));
        if (slug.isBlank()) slug = "org-" + Long.toString(System.currentTimeMillis(), 36);
        String candidate = slug; int suffix = 2;
        while (organizations.findBySlugIgnoreCase(candidate).isPresent()) candidate = slug + "-" + suffix++;
        org.setSlug(candidate); org.setOwner(principal.id()); org.setPlan("FREE"); org.setStatus("ACTIVE");
        if (text(body, "timezone") != null) org.getSettings().setTimezone(text(body, "timezone"));
        org = organizations.save(org);
        try {
            OrganizationMember member = new OrganizationMember();
            member.setOrganizationId(org.getId()); member.setUserId(principal.id()); member.setRole("OWNER");
            member.setJoinedAt(Instant.now()); member = memberships.save(member);
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Organization created successfully",
                    ApiResponse.map("organization", org, "membership", member)));
        } catch (RuntimeException failure) {
            // Compensating cleanup for standalone MongoDB deployments without transactions.
            organizations.deleteById(org.getId());
            throw failure;
        }
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal DeskDropPrincipal principal) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (OrganizationMember member : memberships.findByUserIdOrderByCreatedAtAsc(principal.id())) {
            Organization org = organizations.findById(member.getOrganizationId()).orElse(null);
            if (org == null || !"ACTIVE".equals(org.getStatus())) continue;
            Map<String, Object> item = toOrganizationMap(org);
            item.put("memberRole", member.getRole()); item.put("joinedAt", member.getJoinedAt());
            result.add(item);
        }
        return ApiResponse.list(result, result.size());
    }

    @GetMapping("/current")
    public Map<String, Object> current(@AuthenticationPrincipal DeskDropPrincipal principal,
                                       @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        return ApiResponse.ok(ApiResponse.map("organization", tenant.organization(),
                "memberRole", tenant.membership() == null ? ("ADMIN".equals(principal.role()) ? "ADMIN" : "MEMBER") : tenant.membership().getRole(),
                "isOrgAdmin", tenant.admin()));
    }

    @PatchMapping("/current")
    public Map<String, Object> updateCurrent(@AuthenticationPrincipal DeskDropPrincipal principal,
                                             @RequestHeader(value = "x-organization-id", required = false) String orgId,
                                             @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        requireAdmin(tenant);
        Organization org = tenant.organization();
        String name = text(body, "name");
        if (name != null && !name.isBlank()) org.setName(name.trim());
        Object rawSettings = body.get("settings");
        if (rawSettings instanceof Map<?, ?> settings) {
            if (settings.get("timezone") != null) org.getSettings().setTimezone(settings.get("timezone").toString());
            if (settings.get("bookingGraceMinutes") != null) org.getSettings().setBookingGraceMinutes(clampInt(settings.get("bookingGraceMinutes"), 1, 120));
            if (settings.get("maxBookingDurationHours") != null) org.getSettings().setMaxBookingDurationHours(clampInt(settings.get("maxBookingDurationHours"), 1, 72));
            if (settings.get("allowGuestBookings") != null) org.getSettings().setAllowGuestBookings(Boolean.parseBoolean(settings.get("allowGuestBookings").toString()));
        }
        return ApiResponse.ok("Organization settings updated", organizations.save(org));
    }

    @GetMapping("/current/members")
    public Map<String, Object> members(@AuthenticationPrincipal DeskDropPrincipal principal,
                                       @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false); requireAdmin(tenant);
        List<Map<String, Object>> result = new ArrayList<>();
        for (OrganizationMember member : memberships.findByOrganizationIdOrderByCreatedAtAsc(tenant.organizationId())) {
            User user = users.findById(member.getUserId()).orElse(null);
            result.add(ApiResponse.map("_id", member.getId(), "organizationId", member.getOrganizationId(),
                    "userId", publicUser(user), "role", member.getRole(), "joinedAt", member.getJoinedAt(),
                    "createdAt", member.getCreatedAt(), "updatedAt", member.getUpdatedAt()));
        }
        return ApiResponse.list(result, result.size());
    }

    @PostMapping("/current/members")
    public ResponseEntity<Map<String, Object>> addMember(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        String email = text(body, "email");
        if (email == null || email.isBlank()) throw ApiException.badRequest("User email is required");
        User user = users.findByEmailIgnoreCase(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> ApiException.notFound("No user found with email " + email));
        String role = text(body, "role") == null ? "MEMBER" : text(body, "role").toUpperCase(Locale.ROOT);
        if (!List.of("OWNER", "ADMIN", "MEMBER").contains(role)) throw ApiException.badRequest("Invalid role. Allowed roles: OWNER, ADMIN, MEMBER");
        if ("OWNER".equals(role) && !tenant.owner() && !"ADMIN".equals(principal.role()))
            throw ApiException.forbidden("Only workspace owners can promote a member to OWNER");
        OrganizationMember existing = memberships.findByOrganizationIdAndUserId(tenant.organizationId(), user.getId()).orElse(null);
        if (existing != null) {
            if (("OWNER".equals(existing.getRole()) || "OWNER".equals(role)) && !tenant.owner() && !"ADMIN".equals(principal.role()))
                throw ApiException.forbidden("Only workspace owners can modify owner roles");
            existing.setRole(role);
            return ResponseEntity.ok(ApiResponse.ok("Member role updated to " + role, memberships.save(existing)));
        }
        final String memberRole = role;
        return quotaLocks.withLock(tenant.organizationId(), () -> {
            OrganizationMember duplicate = memberships.findByOrganizationIdAndUserId(tenant.organizationId(), user.getId()).orElse(null);
            if (duplicate != null) {
                duplicate.setRole(memberRole);
                return ResponseEntity.ok(ApiResponse.ok("Member role updated to " + memberRole, memberships.save(duplicate)));
            }
            long count = memberships.countByOrganizationId(tenant.organizationId());
            if (count >= 15) throw new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_LIMIT_EXCEEDED",
                    "Free plan limit reached: Maximum 15 members allowed per organization.");
            OrganizationMember member = new OrganizationMember();
            member.setOrganizationId(tenant.organizationId()); member.setUserId(user.getId()); member.setRole(memberRole); member.setJoinedAt(Instant.now());
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("User added to organization as " + memberRole, memberships.save(member)));
        });
    }

    @PatchMapping("/current/members/{memberId}")
    public Map<String, Object> updateRole(@PathVariable String memberId, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId, @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        MongoIds.requireValid(memberId, "member");
        String role = text(body, "role");
        if (role == null) throw ApiException.badRequest("Role is required");
        role = role.toUpperCase(Locale.ROOT);
        if (!List.of("OWNER", "ADMIN", "MEMBER").contains(role)) throw ApiException.badRequest("Invalid role. Allowed roles: OWNER, ADMIN, MEMBER");
        OrganizationMember member = memberships.findById(memberId).filter(m -> tenant.organizationId().equals(m.getOrganizationId()))
                .orElseThrow(() -> ApiException.notFound("Member not found in this organization"));
        if (("OWNER".equals(role) || "OWNER".equals(member.getRole())) && !tenant.owner() && !"ADMIN".equals(principal.role()))
            throw ApiException.forbidden("Only workspace owners can promote or modify owner roles");
        if ("OWNER".equals(member.getRole()) && !"OWNER".equals(role) && memberships.countByOrganizationIdAndRole(tenant.organizationId(), "OWNER") <= 1)
            throw ApiException.badRequest("Cannot demote the only organization owner");
        member.setRole(role);
        return ApiResponse.ok("Member role updated to " + role, memberships.save(member));
    }

    @DeleteMapping("/current/members/{memberId}")
    public Map<String, Object> removeMember(@PathVariable String memberId, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        MongoIds.requireValid(memberId, "member");
        OrganizationMember member = memberships.findById(memberId).filter(m -> tenant.organizationId().equals(m.getOrganizationId()))
                .orElseThrow(() -> ApiException.notFound("Member not found in this organization"));
        if ("OWNER".equals(member.getRole())) {
            if (!tenant.owner() && !"ADMIN".equals(principal.role())) throw ApiException.forbidden("Only workspace owners can remove an owner");
            if (memberships.countByOrganizationIdAndRole(tenant.organizationId(), "OWNER") <= 1)
                throw ApiException.badRequest("Cannot remove the only organization owner");
        }
        memberships.delete(member);
        return ApiResponse.ok("Member removed from organization", null);
    }

    private static void requireAdmin(TenantContext tenant) {
        if (!tenant.admin()) throw ApiException.forbidden("Access denied: Organization admin or owner role required");
    }

    private static Object publicUser(User user) {
        if (user == null) return null;
        return ApiResponse.map("_id", user.getId(), "name", user.getName(), "email", user.getEmail(),
                "role", user.getRole(), "department", user.getDepartment(), "phone", user.getPhone());
    }

    private static Map<String, Object> toOrganizationMap(Organization org) {
        return ApiResponse.map("_id", org.getId(), "name", org.getName(), "slug", org.getSlug(),
                "owner", org.getOwner(), "plan", org.getPlan(), "status", org.getStatus(), "settings", org.getSettings(),
                "createdAt", org.getCreatedAt(), "updatedAt", org.getUpdatedAt());
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key); return value == null ? null : value.toString();
    }
    private static int clampInt(Object value, int min, int max) {
        int number; try { number = Integer.parseInt(value.toString()); } catch (Exception ex) { number = min; }
        return Math.max(min, Math.min(max, number));
    }
}
