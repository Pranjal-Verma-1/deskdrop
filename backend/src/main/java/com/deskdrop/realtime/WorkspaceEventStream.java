package com.deskdrop.realtime;

import com.deskdrop.api.ApiException;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@RestController
public class WorkspaceEventStream {
    private record Subscription(String organizationId, String userId) {}
    private final ConcurrentMap<SseEmitter, Subscription> subscriptions = new ConcurrentHashMap<>();
    private final TenantResolver tenants;

    public WorkspaceEventStream(TenantResolver tenants) {
        this.tenants = tenants;
    }

    @GetMapping(value = "/api/workspace/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> subscribe(@AuthenticationPrincipal DeskDropPrincipal principal,
                                                @RequestHeader("x-organization-id") String organizationId) {
        TenantContext tenant = tenants.resolve(principal, organizationId, false);
        if ("SUSPENDED".equals(tenant.organization().getStatus()))
            throw ApiException.forbidden("Workspace live updates are unavailable");

        SseEmitter emitter = new SseEmitter(35_000L);
        subscriptions.put(emitter, new Subscription(tenant.organizationId(), principal.id()));
        emitter.onCompletion(() -> subscriptions.remove(emitter));
        emitter.onError(error -> subscriptions.remove(emitter));
        emitter.onTimeout(() -> {
            subscriptions.remove(emitter);
            emitter.complete();
        });
        send(emitter, "ready");
        return ResponseEntity.ok().header("Cache-Control", "no-cache, no-transform")
                .header("X-Accel-Buffering", "no").body(emitter);
    }

    void notifyOrganization(String organizationId) {
        if (organizationId != null) subscriptions.forEach((stream, subscription) -> {
            if (organizationId.equals(subscription.organizationId())) send(stream, "refresh");
        });
    }

    void notifyUser(String userId) {
        if (userId != null) subscriptions.forEach((stream, subscription) -> {
            if (userId.equals(subscription.userId())) send(stream, "refresh");
        });
    }

    private void send(SseEmitter stream, String message) {
        try {
            // The stream carries only a refresh signal. REST rechecks permissions before returning data.
            stream.send(SseEmitter.event().data(message));
        } catch (IOException | IllegalStateException disconnected) {
            subscriptions.remove(stream);
            stream.complete();
        }
    }
}
