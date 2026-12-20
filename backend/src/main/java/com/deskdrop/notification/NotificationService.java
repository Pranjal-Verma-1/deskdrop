package com.deskdrop.notification;

import com.deskdrop.realtime.RealtimeGateway;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.Map;

@Service
public class NotificationService {
    private final NotificationRepository notifications;
    private final RealtimeGateway realtime;

    public NotificationService(NotificationRepository notifications, RealtimeGateway realtime) {
        this.notifications = notifications; this.realtime = realtime;
    }

    public Notification create(String organizationId, String userId, String bookingId, String type,
                               String title, String message, String resourceName) {
        Notification notification = new Notification();
        notification.setOrganizationId(organizationId); notification.setUserId(userId);
        notification.setBookingId(bookingId); notification.setType(type); notification.setTitle(title);
        notification.setMessage(message); notification.setResourceName(resourceName);
        notification = notifications.save(notification);
        realtime.emitUser(userId, "notification:new", notification);
        return notification;
    }
}
