package com.deskdrop.booking;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.notification.NotificationService;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.realtime.RealtimeGateway;
import com.deskdrop.resource.Resource;
import com.deskdrop.resource.ResourceRepository;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import com.deskdrop.user.User;
import com.deskdrop.user.UserRepository;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {
    private static final List<String> CATEGORIES = List.of("SPACES", "AUDIO", "TESTING_HARDWARE", "DISPLAYS", "OTHER");
    private static final List<String> ACTIVE_STATUSES = List.of("CONFIRMED", "ACTIVE");
    private static final List<String> TERMINAL_STATUSES = List.of("COMPLETED", "CANCELLED", "AUTO_RELEASED");
    private final BookingRepository bookings;
    private final ResourceRepository resources;
    private final UserRepository users;
    private final OrganizationMemberRepository memberships;
    private final TenantResolver tenants;
    private final NotificationService notifications;
    private final RealtimeGateway realtime;
    private final MongoTemplate mongo;
    private final String cronSecret;
    private final ConcurrentHashMap<String, ReentrantLock> localLocks = new ConcurrentHashMap<>();

    public BookingController(BookingRepository bookings, ResourceRepository resources, UserRepository users,
                             OrganizationMemberRepository memberships, TenantResolver tenants,
                             NotificationService notifications, RealtimeGateway realtime, MongoTemplate mongo,
                             @Value("${app.cron-secret:}") String cronSecret) {
        this.bookings = bookings; this.resources = resources; this.users = users; this.memberships = memberships;
        this.tenants = tenants; this.notifications = notifications; this.realtime = realtime; this.mongo = mongo;
        this.cronSecret = cronSecret;
    }

    @GetMapping("/availability")
    public Map<String, Object> availability(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestParam String resourceId, @RequestParam String startTime, @RequestParam String endTime) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        MongoIds.requireValid(resourceId, "resource");
        Instant start = parseInstant(startTime), end = parseInstant(endTime);
        validateWindow(start, end);
        enforceBookingWindow(start);
        Resource resource = resources.findByIdAndOrganizationId(resourceId, tenant.organizationId())
                .filter(Resource::isActive).orElseThrow(() -> ApiException.notFound("Resource not found or inactive"));
        if ("MAINTENANCE".equals(resource.getStatus())) return ApiResponse.ok(ApiResponse.map("available", false, "reason", "Resource is under maintenance"));
        Booking conflict = findConflict(tenant.organizationId(), resourceId, start, end, null);
        if (conflict != null) return ApiResponse.ok(ApiResponse.map("available", false,
                "conflict", ApiResponse.map("startTime", conflict.getStartTime(), "endTime", conflict.getEndTime(), "status", conflict.getStatus())));
        return ApiResponse.ok(ApiResponse.map("available", true));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId, @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        String resourceId = text(body, "resourceId"), purpose = text(body, "purpose");
        if (!blank(resourceId)) MongoIds.requireValid(resourceId, "resource");
        if (blank(resourceId) || blank(text(body, "startTime")) || blank(text(body, "endTime")) || blank(purpose))
            throw ApiException.badRequest("Please provide resourceId, startTime, endTime, and purpose");
        if (purpose.trim().length() > 300) throw ApiException.badRequest("Purpose cannot exceed 300 characters");
        Instant start = parseInstant(text(body, "startTime")), end = parseInstant(text(body, "endTime"));
        validateWindow(start, end);
        if (start.isBefore(Instant.now().minusSeconds(300))) throw ApiException.badRequest("Cannot create a booking in the past");
        enforceBookingWindow(start);
        if (tenant.organization().getSettings() != null && tenant.organization().getSettings().getMaxBookingDurationHours() != null) {
            long max = tenant.organization().getSettings().getMaxBookingDurationHours() * 3600L;
            if (end.getEpochSecond() - start.getEpochSecond() > max) throw ApiException.badRequest("Booking duration exceeds organization limit");
        }

        return withResourceLock(tenant.organizationId(), resourceId, () -> {
            Resource resource = resources.findByIdAndOrganizationId(resourceId, tenant.organizationId())
                    .filter(Resource::isActive).orElseThrow(() -> ApiException.notFound("Resource not found or inactive"));
            if ("MAINTENANCE".equals(resource.getStatus())) throw ApiException.badRequest("Resource is under maintenance and cannot be booked");
            Booking conflict = findConflict(tenant.organizationId(), resourceId, start, end, null);
            if (conflict != null) throw ApiException.conflict("BOOKING_CONFLICT", "Double booking conflict: Resource is already booked for this time window");
            Booking booking = new Booking();
            booking.setOrganizationId(tenant.organizationId()); booking.setUserId(principal.id()); booking.setResourceId(resourceId);
            booking.setStartTime(start); booking.setEndTime(end); booking.setPurpose(purpose.trim()); booking.setStatus("CONFIRMED");
            booking = bookings.save(booking);
            realtime.emitOrganization(tenant.organizationId(), "booking:created", ApiResponse.map("organizationId", tenant.organizationId(),
                    "bookingId", booking.getId(), "resourceId", resourceId, "startTime", start, "endTime", end));
            notifications.create(tenant.organizationId(), principal.id(), booking.getId(), "BOOKING_CONFIRMED",
                    "Booking Confirmed", "Your booking for " + resource.getName() + " has been confirmed.", resource.getName());
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toBookingMap(booking, true)));
        });
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestParam(required = false) String resourceId, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean upcoming) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        List<Booking> found;
        if (!blank(resourceId)) {
            MongoIds.requireValid(resourceId, "resource");
            // The original API returns all statuses/history when resourceId is supplied;
            // status and upcoming are independent optional filters applied below.
            found = bookings.findByOrganizationIdAndResourceIdOrderByStartTimeDesc(
                    tenant.organizationId(), resourceId);
        } else {
            found = bookings.findByOrganizationIdAndUserIdOrderByStartTimeDesc(tenant.organizationId(), principal.id());
        }
        Instant now = Instant.now();
        List<Map<String, Object>> result = found.stream()
                .filter(b -> BookingQueryRules.matches(b, status, upcoming, now))
                .map(b -> toBookingMap(b, tenant.admin() || b.getUserId().equals(principal.id())))
                .toList();
        return ApiResponse.list(result, result.size());
    }

    @GetMapping("/{id}")
    public Map<String, Object> getOne(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        MongoIds.requireValid(id, "booking");
        Booking booking = bookings.findByIdAndOrganizationId(id, tenant.organizationId()).orElseThrow(() -> ApiException.notFound("Booking not found"));
        if (!booking.getUserId().equals(principal.id()) && !tenant.admin()) throw ApiException.forbidden("Not authorized to view this booking");
        return ApiResponse.ok(toBookingMap(booking, true));
    }

    @PatchMapping("/{id}/check-in")
    public Map<String, Object> checkIn(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        Booking booking = ownedBooking(id, tenant, principal, false);
        if (!BookingTransitionRules.canCheckIn(booking.getStatus())) throw ApiException.badRequest("Only CONFIRMED bookings can be checked in");
        Instant now = Instant.now();
        if (now.isBefore(booking.getStartTime().minusSeconds(5 * 60L)))
            throw ApiException.badRequest("Check-in is available up to 5 minutes before the booking starts.");
        if (now.isAfter(booking.getEndTime())) throw ApiException.badRequest("Cannot check in: Booking time has already passed.");
        Query transitionQuery = Query.query(new Criteria().andOperator(
                Criteria.where("_id").is(new ObjectId(booking.getId())),
                Criteria.where("organizationId").is(new ObjectId(tenant.organizationId())),
                Criteria.where("userId").is(new ObjectId(principal.id())),
                Criteria.where("status").is("CONFIRMED")));
        Update transition = new Update().set("status", "ACTIVE").set("checkedInAt", now).set("updatedAt", now);
        booking = mongo.findAndModify(transitionQuery, transition,
                FindAndModifyOptions.options().returnNew(true), Booking.class);
        if (booking == null) throw ApiException.conflict("BOOKING_STATE_CHANGED",
                "This booking has already been checked in, cancelled, or automatically released. Refresh and try again.");
        Resource resource = resources.findByIdAndOrganizationId(booking.getResourceId(), tenant.organizationId()).orElse(null);
        if (resource != null && !"MAINTENANCE".equals(resource.getStatus())) {
            resource.setStatus("IN_USE"); resources.save(resource); emitResourceStatus(tenant.organizationId(), resource);
        }
        realtime.emitOrganization(tenant.organizationId(), "booking:checked_in", ApiResponse.map("organizationId", tenant.organizationId(),
                "bookingId", booking.getId(), "resourceId", booking.getResourceId(), "checkedInAt", now));
        notifications.create(tenant.organizationId(), booking.getUserId(), booking.getId(), "BOOKING_CHECKED_IN", "Checked In",
                "You have checked in to " + (resource == null ? "resource" : resource.getName()) + ".", resource == null ? "" : resource.getName());
        return ApiResponse.ok("Successfully checked in to booking", toBookingMap(booking, true));
    }

    @PatchMapping("/{id}/check-out")
    public Map<String, Object> checkOut(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        Booking booking = ownedBooking(id, tenant, principal, false);
        if (!"ACTIVE".equals(booking.getStatus())) throw ApiException.badRequest("Only ACTIVE bookings can be checked out");
        Instant now = Instant.now(); booking.setStatus("COMPLETED"); booking.setCheckedOutAt(now); booking = bookings.save(booking);
        Resource resource = resources.findByIdAndOrganizationId(booking.getResourceId(), tenant.organizationId()).orElse(null);
        if (resource != null && !"MAINTENANCE".equals(resource.getStatus())) {
            String currentBookingId = booking.getId();
            boolean otherActive = bookings.findByOrganizationIdAndResourceIdAndStatusInAndEndTimeAfterOrderByStartTimeAsc(
                    tenant.organizationId(), resource.getId(), List.of("ACTIVE"), now).stream()
                    .anyMatch(b -> !b.getId().equals(currentBookingId));
            if (!otherActive) { resource.setStatus("AVAILABLE"); resources.save(resource); emitResourceStatus(tenant.organizationId(), resource); }
        }
        realtime.emitOrganization(tenant.organizationId(), "booking:checked_out", ApiResponse.map("organizationId", tenant.organizationId(),
                "bookingId", booking.getId(), "resourceId", booking.getResourceId(), "checkedOutAt", now));
        notifications.create(tenant.organizationId(), booking.getUserId(), booking.getId(), "BOOKING_CHECKED_OUT", "Checked Out",
                "You have checked out of " + (resource == null ? "resource" : resource.getName()) + ".", resource == null ? "" : resource.getName());
        return ApiResponse.ok("Successfully checked out of booking", toBookingMap(booking, true));
    }

    @PatchMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        MongoIds.requireValid(id, "booking");
        Booking booking = bookings.findByIdAndOrganizationId(id, tenant.organizationId()).orElseThrow(() -> ApiException.notFound("Booking not found"));
        if (!booking.getUserId().equals(principal.id()) && !tenant.admin()) throw ApiException.forbidden("You can only cancel your own booking");
        if (!"CONFIRMED".equals(booking.getStatus())) throw ApiException.badRequest("Only CONFIRMED bookings can be cancelled");
        booking.setStatus("CANCELLED"); booking = bookings.save(booking);
        realtime.emitOrganization(tenant.organizationId(), "booking:cancelled", ApiResponse.map("organizationId", tenant.organizationId(),
                "bookingId", booking.getId(), "resourceId", booking.getResourceId()));
        Resource resource = resources.findByIdAndOrganizationId(booking.getResourceId(), tenant.organizationId()).orElse(null);
        notifications.create(tenant.organizationId(), booking.getUserId(), booking.getId(), "BOOKING_CANCELLED", "Booking Cancelled",
                "Your booking for " + (resource == null ? "resource" : resource.getName()) + " was cancelled.", resource == null ? "" : resource.getName());
        return ApiResponse.ok("Booking cancelled successfully", toBookingMap(booking, true));
    }

    /** Cron-only endpoint. It is disabled unless CRON_SECRET is configured. */
    @PostMapping("/sweep-ghosts")
    public Map<String, Object> sweepGhosts(@RequestHeader(value = "X-CRON-SECRET", required = false) String suppliedSecret,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestParam(defaultValue = "15") int graceMinutes) {
        if (cronSecret == null || cronSecret.isBlank()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Booking sweep is disabled until CRON_SECRET is configured");
        if (suppliedSecret == null || !java.security.MessageDigest.isEqual(cronSecret.getBytes(), suppliedSecret.getBytes()))
            throw ApiException.unauthorized("Invalid scheduler credential");
        if (graceMinutes < 1 || graceMinutes > 120) throw ApiException.badRequest("graceMinutes must be between 1 and 120");
        TenantContext tenant = tenants.resolve(null, orgId, false);
        Instant cutoff = Instant.now().minusSeconds(graceMinutes * 60L);
        List<Booking> expired = bookings.findByOrganizationIdAndStatusInAndStartTimeBeforeAndEndTimeAfter(
                tenant.organizationId(), List.of("CONFIRMED"), cutoff, Instant.EPOCH);
        List<String> released = new ArrayList<>();
        for (Booking candidate : expired) {
            if (!BookingTransitionRules.canAutoRelease(candidate.getStatus())) continue;
            // Atomic transition prevents check-in and the sweep from overwriting each other.
            Query releaseQuery = Query.query(new Criteria().andOperator(
                    Criteria.where("_id").is(new ObjectId(candidate.getId())),
                    Criteria.where("organizationId").is(new ObjectId(tenant.organizationId())),
                    Criteria.where("status").is("CONFIRMED"),
                    Criteria.where("startTime").lt(cutoff)));
            Instant releasedAt = Instant.now();
            Booking booking = mongo.findAndModify(releaseQuery,
                    new Update().set("status", "AUTO_RELEASED").set("updatedAt", releasedAt),
                    FindAndModifyOptions.options().returnNew(true), Booking.class);
            if (booking == null) continue; // another request changed the booking state first
            released.add(booking.getId());
            realtime.emitOrganization(tenant.organizationId(), "booking:auto_released", ApiResponse.map(
                    "organizationId", tenant.organizationId(), "bookingId", booking.getId(), "resourceId", booking.getResourceId(),
                    "reason", "Ghost booking automatically released (no check-in within " + graceMinutes + " minutes)"));
            Resource resource = resources.findByIdAndOrganizationId(booking.getResourceId(), tenant.organizationId()).orElse(null);
            notifications.create(tenant.organizationId(), booking.getUserId(), booking.getId(), "BOOKING_AUTO_RELEASED",
                    "Booking Auto-Released", "Your unattended booking for " + (resource == null ? "resource" : resource.getName()) + " was automatically released.",
                    resource == null ? "" : resource.getName());
            if (resource != null) {
                boolean otherActiveBooking = !bookings.findByOrganizationIdAndResourceIdAndStatusIn(
                        tenant.organizationId(), resource.getId(), List.of("ACTIVE")).isEmpty();
                if (BookingAnalyticsRules.shouldMarkResourceAvailableAfterGhostRelease(
                        resource.getStatus(), otherActiveBooking)) {
                    resource.setStatus("AVAILABLE");
                    resources.save(resource);
                    emitResourceStatus(tenant.organizationId(), resource);
                }
            }
        }
        return ApiResponse.map("success", true, "message", "Ghost booking sweep completed. Released " + released.size() + " booking(s).",
                "releasedCount", released.size(), "releasedIds", released);
    }

    @GetMapping("/admin")
    public Map<String, Object> adminList(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestParam(required = false) String status, @RequestParam(required = false) String resourceId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false); requireAdmin(tenant);
        if (resourceId != null && !resourceId.isBlank()) MongoIds.requireValid(resourceId, "resource");
        List<Booking> found = bookings.findByOrganizationIdOrderByStartTimeDesc(tenant.organizationId());
        List<Map<String, Object>> result = found.stream()
                .filter(b -> status == null || status.isBlank() || status.equalsIgnoreCase(b.getStatus()))
                .filter(b -> resourceId == null || resourceId.isBlank() || resourceId.equals(b.getResourceId()))
                .map(b -> toBookingMap(b, true)).toList();
        return ApiResponse.list(result, result.size());
    }

    @PatchMapping("/{id}/admin")
    public Map<String, Object> adminUpdate(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId, @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true); requireAdmin(tenant);
        MongoIds.requireValid(id, "booking");
        Booking booking = bookings.findByIdAndOrganizationId(id, tenant.organizationId()).orElseThrow(() -> ApiException.notFound("Booking not found"));
        if (body.get("purpose") != null) {
            String purpose = body.get("purpose").toString().trim();
            if (purpose.isBlank() || purpose.length() > 300) throw ApiException.badRequest("Purpose must contain 1 to 300 characters");
            booking.setPurpose(purpose);
        }
        // Lock every admin mutation, not only time changes, so status changes cannot race a new booking.
        return withResourceLock(tenant.organizationId(), booking.getResourceId(), () -> {
            if (body.get("startTime") != null || body.get("endTime") != null) {
                if (body.get("startTime") == null || body.get("endTime") == null)
                    throw ApiException.badRequest("Provide both startTime and endTime");
                Instant start = parseInstant(body.get("startTime").toString());
                Instant end = parseInstant(body.get("endTime").toString());
                validateWindow(start, end);
                booking.setStartTime(start);
                booking.setEndTime(end);
            }
            String resultingStatus = body.get("status") == null
                    ? booking.getStatus() : body.get("status").toString().toUpperCase(Locale.ROOT);
            if (ACTIVE_STATUSES.contains(resultingStatus)) {
                Booking conflict = findConflict(tenant.organizationId(), booking.getResourceId(),
                        booking.getStartTime(), booking.getEndTime(), booking.getId());
                if (conflict != null)
                    throw ApiException.conflict("BOOKING_CONFLICT", "Time slot conflict with existing booking");
            }
            return finishAdminUpdate(booking, tenant, body);
        });
    }

    @GetMapping("/admin/analytics")
    public Map<String, Object> analytics(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false); requireAdmin(tenant);
        List<Resource> resourceList = resources.findByOrganizationIdOrderByCategoryAscNameAsc(tenant.organizationId());
        List<Booking> bookingList = bookings.findByOrganizationIdOrderByStartTimeDesc(tenant.organizationId());
        Instant now = Instant.now();
        long activeBookings = bookingList.stream().filter(b -> "ACTIVE".equals(b.getStatus())).count();
        long upcoming = bookingList.stream().filter(b -> "CONFIRMED".equals(b.getStatus()) && b.getStartTime().isAfter(now)).count();
        long available = resourceList.stream().filter(r -> "AVAILABLE".equals(r.getStatus())).count();
        long inUse = resourceList.stream().filter(r -> "IN_USE".equals(r.getStatus())).count();
        long maintenance = resourceList.stream().filter(r -> "MAINTENANCE".equals(r.getStatus())).count();
        long activeResources = resourceList.stream().filter(Resource::isActive).count();
        long activeMembers = memberships.countByOrganizationId(tenant.organizationId());
        int useRate = activeResources == 0 ? 0 : (int) Math.round((double) inUse / activeResources * 100);
        List<Map<String, Object>> mapped = bookingList.stream().map(b -> toBookingMap(b, true)).toList();
        ZoneId organizationZone = safeZoneId(tenant.organization().getSettings() == null
                ? null : tenant.organization().getSettings().getTimezone());
        LocalDate organizationToday = LocalDate.now(organizationZone);
        List<Map<String, Object>> today = bookingList.stream()
                .filter(b -> BookingAnalyticsRules.overlapsDay(b, organizationToday, organizationZone))
                .limit(10).map(b -> toBookingMap(b, true)).toList();
        List<Map<String, Object>> next = bookingList.stream()
                .filter(b -> BookingAnalyticsRules.isUpcoming(b, now))
                .sorted(Comparator.comparing(Booking::getStartTime))
                .limit(10).map(b -> toBookingMap(b, true)).toList();
        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        CATEGORIES.forEach(c -> categoryCounts.put(c, 0L));
        Map<String, Long> resourceCounts = new LinkedHashMap<>();
        for (Booking b : bookingList) {
            if (!"CANCELLED".equals(b.getStatus())) {
                resourceCounts.merge(b.getResourceId(), 1L, Long::sum);
                Resource r = resourceList.stream().filter(x -> x.getId().equals(b.getResourceId())).findFirst().orElse(null);
                if (r != null) categoryCounts.merge(r.getCategory(), 1L, Long::sum);
            }
        }
        List<Map<String, Object>> resourceCountsList = resourceList.stream().map(r -> ApiResponse.map("_id", r.getId(), "name", r.getName(),
                "category", r.getCategory(), "location", r.getLocation(), "status", r.getStatus(), "bookingCount", resourceCounts.getOrDefault(r.getId(), 0L)))
                .sorted(Comparator.comparingLong(m -> -((Number)m.get("bookingCount")).longValue())).toList();
        Map<String, Object> metrics = ApiResponse.map("totalResources", resourceList.size(), "activeResources", activeResources,
                "availableResources", available, "inUseResources", inUse, "maintenanceResources", maintenance,
                "totalBookings", bookingList.size(), "activeBookings", activeBookings, "upcomingBookings", upcoming,
                "currentInUseRate", useRate, "totalMembers", activeMembers);
        Map<String, Object> plan = ApiResponse.map("plan", tenant.organization().getPlan(), "status", tenant.organization().getStatus(),
                "maxResources", 10, "maxMembers", 15, "maxBookingAdvanceDays", 7, "currentResources", activeResources,
                "currentMembers", activeMembers, "resourceCapacityPct", Math.min(100, activeResources * 10),
                "memberCapacityPct", Math.min(100, (int)Math.round(activeMembers / 15.0 * 100)));
        Map<String, Object> data = ApiResponse.map("metrics", metrics, "planLimits", plan, "categoryBookingCounts", categoryCounts,
                "mostBookedResources", resourceCountsList.stream().limit(5).toList(), "allResourceBookingCounts", resourceCountsList,
                "todayBookings", today, "upcomingBookingsList", next, "recentActivity", mapped.stream().limit(10).toList(),
                "resourceStatuses", resourceList.stream().map(r -> ApiResponse.map("_id", r.getId(), "name", r.getName(),
                        "category", r.getCategory(), "status", r.getStatus(), "location", r.getLocation())).toList());
        return ApiResponse.ok(data);
    }

    private Map<String, Object> finishAdminUpdate(Booking booking, TenantContext tenant, Map<String, Object> body) {
        if (body.get("status") != null) {
            String status = body.get("status").toString().toUpperCase(Locale.ROOT);
            if (!List.of("CONFIRMED", "ACTIVE", "COMPLETED", "CANCELLED", "AUTO_RELEASED").contains(status)) throw ApiException.badRequest("Invalid booking status");
            booking.setStatus(status);
            Resource resource = resources.findByIdAndOrganizationId(booking.getResourceId(), tenant.organizationId()).orElse(null);
            if (resource != null && !"MAINTENANCE".equals(resource.getStatus())) {
                if ("ACTIVE".equals(status)) {
                    resource.setStatus("IN_USE");
                } else if (TERMINAL_STATUSES.contains(status)) {
                    String currentBookingId = booking.getId();
                    boolean anotherActiveBooking = bookings
                            .findByOrganizationIdAndResourceIdAndStatusInAndEndTimeAfterOrderByStartTimeAsc(
                                    tenant.organizationId(), resource.getId(), List.of("ACTIVE"), Instant.now())
                            .stream().anyMatch(other -> !other.getId().equals(currentBookingId));
                    if (!anotherActiveBooking) resource.setStatus("AVAILABLE");
                }
                resources.save(resource);
                emitResourceStatus(tenant.organizationId(), resource);
            }
        }
        return ApiResponse.ok(bookings.save(booking) == null ? null : toBookingMap(booking, true));
    }

    private Booking ownedBooking(String id, TenantContext tenant, DeskDropPrincipal principal, boolean allowAdmin) {
        MongoIds.requireValid(id, "booking");
        Booking b = bookings.findByIdAndOrganizationId(id, tenant.organizationId()).orElseThrow(() -> ApiException.notFound("Booking not found"));
        if (!b.getUserId().equals(principal.id()) && !(allowAdmin && tenant.admin()))
            throw ApiException.forbidden("You can only manage your own booking");
        return b;
    }

    private Booking findConflict(String organizationId, String resourceId, Instant start, Instant end, String excludeId) {
        return bookings.findByOrganizationIdAndResourceIdAndStatusInAndStartTimeLessThanAndEndTimeGreaterThan(
                organizationId, resourceId, ACTIVE_STATUSES, end, start).stream()
                .filter(b -> excludeId == null || !excludeId.equals(b.getId())).findFirst().orElse(null);
    }

    private <T> T withResourceLock(String organizationId, String resourceId, java.util.function.Supplier<T> action) {
        if (!ObjectId.isValid(resourceId) || !ObjectId.isValid(organizationId))
            throw ApiException.badRequest("Invalid organization or resource ID");
        String key = organizationId + ":" + resourceId;
        ReentrantLock local = localLocks.computeIfAbsent(key, ignored -> new ReentrantLock());
        boolean acquired = false;
        String lockId = UUID.randomUUID().toString();
        ObjectId resourceObjectId = new ObjectId(resourceId);
        try {
            acquired = local.tryLock(5, TimeUnit.SECONDS);
            if (!acquired) throw ApiException.conflict("BOOKING_CONFLICT", "Resource is busy. Please try again.");
            // Match the Node/Mongoose lock contract: the resource ObjectId is _id, and
            // a unique lockId token owns the lease until expiresAt or explicit release.
            long deadline = System.currentTimeMillis() + 5000;
            while (true) {
                try {
                    Instant now = Instant.now();
                    Criteria leaseAvailable = new Criteria().orOperator(
                            Criteria.where("expiresAt").lt(now), Criteria.where("expiresAt").exists(false));
                    Query query = Query.query(new Criteria().andOperator(
                            Criteria.where("_id").is(resourceObjectId), leaseAvailable));
                    Update update = new Update().set("organizationId", new ObjectId(organizationId))
                            .set("lockId", lockId).set("expiresAt", now.plusSeconds(8));
                    ResourceLock lease = mongo.findAndModify(query, update,
                            FindAndModifyOptions.options().upsert(true).returnNew(true), ResourceLock.class);
                    if (lease != null && lockId.equals(lease.getLockId())) break;
                } catch (org.springframework.dao.DuplicateKeyException | com.mongodb.MongoWriteException ex) {
                    if (System.currentTimeMillis() >= deadline)
                        throw ApiException.conflict("BOOKING_CONFLICT", "Resource is currently busy. Please try again shortly.");
                    Thread.sleep(100);
                }
                if (System.currentTimeMillis() >= deadline)
                    throw ApiException.conflict("BOOKING_CONFLICT", "Resource is currently busy. Please try again shortly.");
            }
            return action.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw ApiException.conflict("BOOKING_CONFLICT", "Booking request interrupted");
        } finally {
            try {
                Query query = Query.query(Criteria.where("_id").is(resourceObjectId).and("lockId").is(lockId));
                mongo.remove(query, ResourceLock.class);
            } catch (Exception ignored) {}
            if (acquired) local.unlock();
            if (!local.hasQueuedThreads()) localLocks.remove(key, local);
        }
    }

    private Map<String, Object> toBookingMap(Booking booking, boolean includeUser) {
        Resource resource = resources.findById(booking.getResourceId()).orElse(null);
        User user = includeUser ? users.findById(booking.getUserId()).orElse(null) : null;
        Map<String, Object> resourceMap = resource == null ? null : ApiResponse.map("_id", resource.getId(), "name", resource.getName(),
                "category", resource.getCategory(), "location", resource.getLocation(), "status", resource.getStatus(), "image", resource.getImage());
        Map<String, Object> userMap = user == null ? null : ApiResponse.map("_id", user.getId(), "name", user.getName(), "email", user.getEmail(), "role", user.getRole());
        return ApiResponse.map("_id", booking.getId(), "organizationId", booking.getOrganizationId(), "userId", userMap == null ? booking.getUserId() : userMap,
                "resourceId", resourceMap == null ? booking.getResourceId() : resourceMap, "startTime", booking.getStartTime(),
                "endTime", booking.getEndTime(), "purpose", booking.getPurpose(), "status", booking.getStatus(),
                "checkedInAt", booking.getCheckedInAt(), "checkedOutAt", booking.getCheckedOutAt(),
                "createdAt", booking.getCreatedAt(), "updatedAt", booking.getUpdatedAt());
    }

    private void emitResourceStatus(String organizationId, Resource resource) {
        realtime.emitOrganization(organizationId, "resource:status_changed", ApiResponse.map("organizationId", organizationId,
                "resourceId", resource.getId(), "status", resource.getStatus(), "timestamp", Instant.now()));
    }

    private void enforceBookingWindow(Instant start) {
        if (start.isAfter(Instant.now().plusSeconds(7 * 24 * 3600L)))
            throw new ApiException(HttpStatus.BAD_REQUEST, "BOOKING_WINDOW_EXCEEDED", "Free plan policy: Bookings can only be scheduled up to 7 days in advance.");
    }

    private static void validateWindow(Instant start, Instant end) {
        if (start == null || end == null || !start.isBefore(end)) throw ApiException.badRequest("startTime must be before endTime");
    }
    private static Instant parseInstant(String value) {
        try { return Instant.parse(value); }
        catch (DateTimeParseException ignored) {
            try { return OffsetDateTime.parse(value).toInstant(); }
            catch (DateTimeParseException ignored2) {
                try { return LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toInstant(); }
                catch (DateTimeParseException ex) { throw ApiException.badRequest("Invalid date format"); }
            }
        }
    }
    private static ZoneId safeZoneId(String timezone) {
        if (timezone == null || timezone.isBlank()) return ZoneId.of("UTC");
        try { return ZoneId.of(timezone); }
        catch (java.time.DateTimeException invalidZone) { return ZoneId.of("UTC"); }
    }

    private static void requireAdmin(TenantContext tenant) {
        if (!tenant.admin()) throw ApiException.forbidden("Access denied: Organization admin or owner role required");
    }
    private static String text(Map<String, Object> body, String key) { Object value = body.get(key); return value == null ? null : value.toString(); }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
