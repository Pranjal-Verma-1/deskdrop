package com.deskdrop.platform;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.booking.BookingRepository;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMember;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.realtime.RealtimeGateway;
import com.deskdrop.resource.Resource;
import com.deskdrop.resource.ResourceRepository;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.user.User;
import com.deskdrop.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/platform")
public class PlatformController {
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;
    private final ResourceRepository resources;
    private final BookingRepository bookings;
    private final UserRepository users;
    private final RealtimeGateway realtime;

    public PlatformController(OrganizationRepository organizations, OrganizationMemberRepository memberships,
            ResourceRepository resources, BookingRepository bookings, UserRepository users, RealtimeGateway realtime) {
        this.organizations = organizations; this.memberships = memberships; this.resources = resources;
        this.bookings = bookings; this.users = users; this.realtime = realtime;
    }

    @GetMapping("/metrics")
    public Map<String, Object> metrics(@AuthenticationPrincipal DeskDropPrincipal principal) {
        requirePlatformAdmin(principal);
        long totalOrgs = organizations.count();
        long activeOrgs = organizations.countByStatus("ACTIVE");
        long suspendedOrgs = organizations.countByStatus("SUSPENDED");
        long totalUsers = users.count();
        long totalResources = resources.count();
        long totalBookings = bookings.count();
        return ApiResponse.ok(ApiResponse.map("totalOrganizations", totalOrgs, "activeOrganizations", activeOrgs,
                "suspendedOrganizations", suspendedOrgs, "totalUsers", totalUsers, "registeredUsers", totalUsers,
                "totalResources", totalResources, "totalBookings", totalBookings));
    }

    @GetMapping("/organizations")
    public Map<String, Object> organizations(@AuthenticationPrincipal DeskDropPrincipal principal) {
        requirePlatformAdmin(principal);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Organization org : organizations.findAllByOrderByCreatedAtDesc()) {
            User owner = users.findById(org.getOwner()).orElse(null);
            result.add(ApiResponse.map("_id", org.getId(), "name", org.getName(), "slug", org.getSlug(),
                    "owner", owner == null ? null : publicUser(owner), "plan", org.getPlan(), "status", org.getStatus(),
                    "settings", org.getSettings(), "memberCount", memberships.countByOrganizationId(org.getId()),
                    "resourceCount", resources.countByOrganizationIdAndIsActiveTrue(org.getId()),
                    "bookingCount", bookings.countByOrganizationId(org.getId()),
                    "createdAt", org.getCreatedAt(), "updatedAt", org.getUpdatedAt()));
        }
        return ApiResponse.list(result, result.size());
    }

    @GetMapping("/organizations/{id}")
    public Map<String, Object> details(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal) {
        requirePlatformAdmin(principal);
        MongoIds.requireValid(id, "organization");
        Organization org = organizations.findById(id).orElseThrow(() -> ApiException.notFound("Organization not found"));
        User owner = users.findById(org.getOwner()).orElse(null);
        List<Map<String, Object>> memberData = memberships.findByOrganizationIdOrderByCreatedAtAsc(id).stream()
                .map(member -> memberMap(member, users.findById(member.getUserId()).orElse(null))).toList();
        List<Map<String, Object>> resourceData = resources.findByOrganizationIdOrderByCategoryAscNameAsc(id).stream()
                .map(resource -> ApiResponse.map("_id", resource.getId(), "name", resource.getName(),
                        "category", resource.getCategory(), "status", resource.getStatus(),
                        "isActive", resource.isActive(), "location", resource.getLocation())).toList();
        Map<String, Object> orgMap = ApiResponse.map("_id", org.getId(), "name", org.getName(), "slug", org.getSlug(),
                "owner", owner == null ? null : publicUser(owner), "plan", org.getPlan(), "status", org.getStatus(),
                "settings", org.getSettings(), "createdAt", org.getCreatedAt(), "updatedAt", org.getUpdatedAt());
        long activeResources = resourceData.stream().filter(r -> Boolean.TRUE.equals(r.get("isActive"))).count();
        return ApiResponse.ok(ApiResponse.map("organization", orgMap, "memberCount", memberData.size(),
                "resourceCount", activeResources, "totalResources", resourceData.size(),
                "bookingCount", bookings.countByOrganizationId(id), "members", memberData, "resources", resourceData));
    }

    @PatchMapping("/organizations/{id}/status")
    public Map<String, Object> updateStatus(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
                                            @RequestBody Map<String, Object> body) {
        requirePlatformAdmin(principal);
        MongoIds.requireValid(id, "organization");
        String status = body.get("status") == null ? "" : body.get("status").toString().toUpperCase();
        if (!List.of("ACTIVE", "SUSPENDED").contains(status))
            throw ApiException.badRequest("Invalid status. Permitted values: ACTIVE, SUSPENDED");
        Organization org = organizations.findById(id).orElseThrow(() -> ApiException.notFound("Organization not found"));
        org.setStatus(status);
        org = organizations.save(org);
        if ("SUSPENDED".equals(status)) realtime.suspendOrganization(org.getId());
        return ApiResponse.ok("Organization \"" + org.getName() + "\" status updated to " + status, org);
    }

    private static void requirePlatformAdmin(DeskDropPrincipal principal) {
        if (principal == null || !"ADMIN".equals(principal.role())) throw ApiException.forbidden("Platform administrator access required");
    }
    private static Map<String, Object> publicUser(User user) {
        return ApiResponse.map("_id", user.getId(), "name", user.getName(), "email", user.getEmail(), "role", user.getRole());
    }
    private static Map<String, Object> memberMap(OrganizationMember member, User user) {
        return ApiResponse.map("_id", member.getId(), "organizationId", member.getOrganizationId(),
                "userId", user == null ? member.getUserId() : ApiResponse.map("_id", user.getId(), "name", user.getName(),
                        "email", user.getEmail(), "department", user.getDepartment(), "phone", user.getPhone()),
                "role", member.getRole(), "joinedAt", member.getJoinedAt(), "createdAt", member.getCreatedAt(), "updatedAt", member.getUpdatedAt());
    }
}
