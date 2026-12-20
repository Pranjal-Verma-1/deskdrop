package com.deskdrop.notification;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationRepository notifications;
    private final TenantResolver tenants;
    public NotificationController(NotificationRepository notifications, TenantResolver tenants) {
        this.notifications = notifications; this.tenants = tenants;
    }

    @GetMapping
    public Map<String, Object> get(@AuthenticationPrincipal DeskDropPrincipal principal,
                                   @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        List<Notification> data = notifications.findTop50ByOrganizationIdAndUserIdOrderByCreatedAtDesc(tenant.organizationId(), principal.id());
        long unread = notifications.countByOrganizationIdAndUserIdAndIsReadFalse(tenant.organizationId(), principal.id());
        Map<String, Object> response = ApiResponse.list(data, data.size()); response.put("unreadCount", unread); return response;
    }

    @PatchMapping("/{id}/read")
    public Map<String, Object> markRead(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
                                        @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        MongoIds.requireValid(id, "notification");
        Notification notification = notifications.findByIdAndOrganizationIdAndUserId(id, tenant.organizationId(), principal.id())
                .orElseThrow(() -> ApiException.notFound("Notification not found"));
        notification.setRead(true); notification = notifications.save(notification);
        long unread = notifications.countByOrganizationIdAndUserIdAndIsReadFalse(tenant.organizationId(), principal.id());
        Map<String, Object> result = ApiResponse.ok(notification); result.put("unreadCount", unread); return result;
    }

    @PatchMapping("/read-all")
    public Map<String, Object> markAllRead(@AuthenticationPrincipal DeskDropPrincipal principal,
                                           @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        List<Notification> unread = notifications.findByOrganizationIdAndUserIdAndIsReadFalse(tenant.organizationId(), principal.id());
        unread.forEach(n -> n.setRead(true)); notifications.saveAll(unread);
        return ApiResponse.map("success", true, "message", "All notifications marked as read", "unreadCount", 0);
    }
}
