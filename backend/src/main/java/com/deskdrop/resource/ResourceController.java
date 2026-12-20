package com.deskdrop.resource;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.booking.Booking;
import com.deskdrop.booking.BookingRepository;
import com.deskdrop.realtime.RealtimeGateway;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/resources")
public class ResourceController {
    private static final List<String> CATEGORIES = List.of("SPACES", "AUDIO", "TESTING_HARDWARE", "DISPLAYS", "OTHER");
    private static final List<String> STATUSES = List.of("AVAILABLE", "IN_USE", "MAINTENANCE");
    private final ResourceRepository resources;
    private final BookingRepository bookings;
    private final TenantResolver tenants;
    private final RealtimeGateway realtime;
    private final OrganizationQuotaLock quotaLocks;

    public ResourceController(ResourceRepository resources, BookingRepository bookings, TenantResolver tenants,
                              RealtimeGateway realtime, OrganizationQuotaLock quotaLocks) {
        this.resources = resources; this.bookings = bookings; this.tenants = tenants;
        this.realtime = realtime; this.quotaLocks = quotaLocks;
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestParam(required = false) String category, @RequestParam(required = false) String status,
            @RequestParam(required = false) String search, @RequestParam(defaultValue = "false") boolean includeInactive) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        if (category != null && !category.isBlank() && !CATEGORIES.contains(category.toUpperCase(Locale.ROOT)))
            throw ApiException.badRequest("Invalid category filter. Allowed categories: " + String.join(", ", CATEGORIES));
        if (status != null && !status.isBlank() && !STATUSES.contains(status.toUpperCase(Locale.ROOT)))
            throw ApiException.badRequest("Invalid status filter. Allowed statuses: " + String.join(", ", STATUSES));
        List<Resource> found = includeInactive && tenant.admin()
                ? resources.findByOrganizationIdOrderByCategoryAscNameAsc(tenant.organizationId())
                : resources.findByOrganizationIdAndIsActiveTrueOrderByCategoryAscNameAsc(tenant.organizationId());
        String categoryFilter = category == null ? null : category.toUpperCase(Locale.ROOT);
        String statusFilter = status == null ? null : status.toUpperCase(Locale.ROOT);
        String term = search == null ? null : search.trim().toLowerCase(Locale.ROOT);
        List<Resource> filtered = found.stream()
                .filter(r -> categoryFilter == null || categoryFilter.isBlank() || categoryFilter.equals(r.getCategory()))
                .filter(r -> statusFilter == null || statusFilter.isBlank() || statusFilter.equals(r.getStatus()))
                .filter(r -> term == null || term.isBlank() || contains(r.getName(), term)
                        || contains(r.getDescription(), term) || contains(r.getLocation(), term))
                .toList();
        return ApiResponse.list(filtered, filtered.size());
    }

    @GetMapping("/{id}")
    public Map<String, Object> getOne(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
                                      @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        MongoIds.requireValid(id, "resource");
        Resource resource = resources.findByIdAndOrganizationId(id, tenant.organizationId())
                .orElseThrow(() -> ApiException.notFound("Resource not found"));
        List<Map<String, Object>> schedule = bookings
                .findByOrganizationIdAndResourceIdAndStatusInAndEndTimeAfterOrderByStartTimeAsc(
                        tenant.organizationId(), id, List.of("CONFIRMED", "ACTIVE"), Instant.now())
                .stream().map(b -> ApiResponse.map("_id", b.getId(), "startTime", b.getStartTime(),
                        "endTime", b.getEndTime(), "status", b.getStatus()))
                .toList();
        // Keep shared availability data privacy-preserving even for authenticated members.
        // Do not expose booking purpose or employee identity in the resource schedule.
        return ApiResponse.ok(ApiResponse.map("resource", resource, "upcomingBookings", schedule));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId, @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        String name = text(body, "name"), category = upper(text(body, "category"));
        String description = text(body, "description"), location = text(body, "location");
        if (blank(name) || blank(category) || blank(description) || blank(location))
            throw ApiException.badRequest("Please provide name, category, description, and location");
        if (!CATEGORIES.contains(category)) throw ApiException.badRequest("Invalid category. Allowed categories: " + String.join(", ", CATEGORIES));
        String status = text(body, "status") == null ? "AVAILABLE" : upper(text(body, "status"));
        if (!STATUSES.contains(status)) throw ApiException.badRequest("Invalid resource status");

        return quotaLocks.withLock(tenant.organizationId(), () -> {
            ResourceQuotaPolicy.ensureCanAdd(resources.countByOrganizationIdAndIsActiveTrue(tenant.organizationId()));
            Resource resource = new Resource();
            resource.setOrganizationId(tenant.organizationId()); resource.setName(name.trim()); resource.setCategory(category);
            resource.setDescription(description.trim()); resource.setLocation(location.trim()); resource.setImage(text(body, "image"));
            resource.setStatus(status); resource.setActive(true);
            Object specs = body.get("specifications");
            if (specs instanceof Map<?, ?> map) {
                LinkedHashMap<String, String> values = new LinkedHashMap<>();
                map.forEach((k, v) -> values.put(String.valueOf(k), v == null ? "" : String.valueOf(v)));
                resource.setSpecifications(values);
            }
            return ResponseEntity.status(201).body(ApiResponse.ok(resources.save(resource)));
        });
    }

    @PatchMapping("/{id}")
    public Map<String, Object> update(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId, @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        MongoIds.requireValid(id, "resource");
        return quotaLocks.withLock(tenant.organizationId(), () -> {
            Resource resource = resources.findByIdAndOrganizationId(id, tenant.organizationId())
                    .orElseThrow(() -> ApiException.notFound("Resource not found"));
            boolean requestedActive = body.containsKey("isActive") ? parseBoolean(body.get("isActive")) : resource.isActive();
            if (requestedActive && !resource.isActive()) {
                ResourceQuotaPolicy.ensureCanAdd(resources.countByOrganizationIdAndIsActiveTrue(tenant.organizationId()));
            }
            applyUpdate(resource, body);
            Resource saved = resources.save(resource);
            if (body.get("status") != null) realtime.emitOrganization(tenant.organizationId(), "resource:status_changed",
                    ApiResponse.map("organizationId", tenant.organizationId(), "resourceId", saved.getId(),
                            "status", saved.getStatus(), "timestamp", Instant.now()));
            return ApiResponse.ok(saved);
        });
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        MongoIds.requireValid(id, "resource");
        return quotaLocks.withLock(tenant.organizationId(), () -> {
            Resource resource = resources.findByIdAndOrganizationId(id, tenant.organizationId())
                    .orElseThrow(() -> ApiException.notFound("Resource not found"));
            boolean hasFuture = !bookings.findByOrganizationIdAndResourceIdAndStatusInAndEndTimeAfterOrderByStartTimeAsc(
                    tenant.organizationId(), id, List.of("CONFIRMED", "ACTIVE"), Instant.now()).isEmpty();
            if (hasFuture) throw ApiException.badRequest("Cannot delete resource with active or upcoming bookings. Cancel those bookings first or deactivate the resource.");
            resource.setActive(false);
            return ApiResponse.ok("Resource successfully deactivated", resources.save(resource));
        });
    }

    private static void applyUpdate(Resource resource, Map<String, Object> body) {
        if (body.get("name") != null) {
            String name = body.get("name").toString().trim();
            if (name.isBlank() || name.length() > 120) throw ApiException.badRequest("Resource name must contain 1 to 120 characters");
            resource.setName(name);
        }
        if (body.get("description") != null) resource.setDescription(body.get("description").toString().trim());
        if (body.get("location") != null) resource.setLocation(body.get("location").toString().trim());
        if (body.containsKey("image")) resource.setImage(text(body, "image"));
        if (body.containsKey("specifications")) {
            if (!(body.get("specifications") instanceof Map<?, ?> map)) throw ApiException.badRequest("Specifications must be an object");
            LinkedHashMap<String, String> values = new LinkedHashMap<>();
            map.forEach((k, v) -> values.put(String.valueOf(k), v == null ? "" : String.valueOf(v)));
            resource.setSpecifications(values);
        }
        if (body.get("category") != null) {
            String category = upper(text(body, "category"));
            if (!CATEGORIES.contains(category)) throw ApiException.badRequest("Invalid resource category");
            resource.setCategory(category);
        }
        if (body.get("status") != null) {
            String status = upper(text(body, "status"));
            if (!STATUSES.contains(status)) throw ApiException.badRequest("Invalid resource status");
            resource.setStatus(status);
        }
        if (body.containsKey("isActive")) resource.setActive(parseBoolean(body.get("isActive")));
    }

    private static boolean parseBoolean(Object value) {
        if (value instanceof Boolean bool) return bool;
        if (value != null && ("true".equalsIgnoreCase(value.toString()) || "false".equalsIgnoreCase(value.toString())))
            return Boolean.parseBoolean(value.toString());
        throw ApiException.badRequest("isActive must be a boolean");
    }

    private static void requireAdmin(TenantContext tenant) {
        if (!tenant.admin()) throw ApiException.forbidden("Access denied: Organization admin or owner role required");
    }
    private static boolean contains(String value, String term) { return value != null && value.toLowerCase(Locale.ROOT).contains(term); }
    private static String text(Map<String, Object> body, String key) { Object value = body.get(key); return value == null ? null : value.toString(); }
    private static String upper(String value) { return value == null ? null : value.toUpperCase(Locale.ROOT); }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
