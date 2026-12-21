package com.deskdrop.realtime;

import com.corundumstudio.socketio.Configuration;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.JwtService;
import com.deskdrop.user.User;
import com.deskdrop.user.UserRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Socket.IO adapter for the existing React socket.io-client event contract. */
@Component
public class RealtimeGateway {
    private static final Logger log = LoggerFactory.getLogger(RealtimeGateway.class);
    private final WorkspaceEventStream workspaceEvents;
    private final JwtService jwtService;
    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;
    private final boolean enabled;
    private final int port;
    private final String allowedOrigin;
    private SocketIOServer server;
    private final Map<UUID, String> authenticatedUsers = new ConcurrentHashMap<>();

    public RealtimeGateway(WorkspaceEventStream workspaceEvents, JwtService jwtService, UserRepository users,
                           OrganizationRepository organizations, OrganizationMemberRepository memberships,
                           @Value("${app.socket.enabled:true}") boolean enabled,
                           @Value("${app.socket.port:8081}") int port,
                           @Value("${app.cors.socket-origin:http://localhost:5173}") String allowedOrigin) {
        this.workspaceEvents = workspaceEvents;
        this.jwtService = jwtService;
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.enabled = enabled;
        this.port = port;
        this.allowedOrigin = allowedOrigin == null ? "http://localhost:5173" : allowedOrigin.split(",")[0].trim();
    }

    @PostConstruct
    public void start() {
        if (!enabled) return;
        Configuration config = new Configuration();
        config.setHostname("0.0.0.0");
        config.setPort(port);
        config.setOrigin(allowedOrigin);
        server = new SocketIOServer(config);
        server.addConnectListener(client -> {
            String token = client.getHandshakeData().getSingleUrlParam("token");
            try {
                String userId = jwtService.userId(token);
                User user = users.findById(userId).orElse(null);
                if (user == null) {
                    client.disconnect();
                    return;
                }
                authenticatedUsers.put(client.getSessionId(), userId);
            } catch (Exception ex) {
                // A socket must be authenticated before it can join any private room.
                client.disconnect();
            }
        });
        server.addDisconnectListener(client -> authenticatedUsers.remove(client.getSessionId()));

        server.addEventListener("join:user", String.class, (client, requestedUserId, ack) -> {
            String authenticatedUserId = authenticatedUsers.get(client.getSessionId());
            if (authenticatedUserId != null) client.joinRoom("user:" + authenticatedUserId);
        });
        server.addEventListener("join:org", Map.class, (client, payload, ack) -> {
            String userId = authenticatedUsers.get(client.getSessionId());
            if (userId == null || payload == null) return;
            Object rawOrgId = payload.get("orgId");
            if (rawOrgId == null) return;
            String orgId = rawOrgId.toString();
            Organization org = organizations.findById(orgId).orElse(null);
            if (org == null || "SUSPENDED".equals(org.getStatus())) {
                client.sendEvent("error:suspended", Map.of("code", "ORGANIZATION_SUSPENDED", "organizationId", orgId,
                        "message", "Organization is suspended. Real-time events disabled."));
                return;
            }
            User user = users.findById(userId).orElse(null);
            boolean member = memberships.findByOrganizationIdAndUserId(orgId, userId).isPresent();
            if (!member && (user == null || !"ADMIN".equals(user.getRole()))) {
                client.sendEvent("error:unauthorized", Map.of("message", "Not authorized to join this organization room"));
                return;
            }
            client.joinRoom("org:" + orgId);
        });
        server.addEventListener("leave:org", String.class, (client, orgId, ack) -> {
            String userId = authenticatedUsers.get(client.getSessionId());
            if (userId != null && orgId != null) client.leaveRoom("org:" + orgId);
        });
        server.start();
        log.info("DeskDrop Socket.IO adapter listening on port {}", port);
    }

    public void emitOrganization(String organizationId, String event, Object payload) {
        workspaceEvents.notifyOrganization(organizationId);
        if (server != null && organizationId != null) server.getRoomOperations("org:" + organizationId).sendEvent(event, payload);
    }

    public void emitUser(String userId, String event, Object payload) {
        workspaceEvents.notifyUser(userId);
        if (server != null && userId != null) server.getRoomOperations("user:" + userId).sendEvent(event, payload);
    }

    public void suspendOrganization(String organizationId) {
        workspaceEvents.notifyOrganization(organizationId);
        if (server == null || organizationId == null) return;
        String room = "org:" + organizationId;
        server.getRoomOperations(room).sendEvent("org:suspended", Map.of(
                "orgId", organizationId,
                "code", "ORGANIZATION_SUSPENDED",
                "message", "This organization has been suspended by platform administration."));
        server.getRoomOperations(room).getClients().forEach(client -> client.leaveRoom(room));
    }

    @PreDestroy
    public void stop() {
        if (server != null) server.stop();
    }
}
