package com.deskdrop.notification;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends MongoRepository<Notification, String> {
    List<Notification> findTop50ByOrganizationIdAndUserIdOrderByCreatedAtDesc(String organizationId, String userId);
    List<Notification> findByOrganizationIdAndUserIdAndIsReadFalse(String organizationId, String userId);
    Optional<Notification> findByIdAndOrganizationIdAndUserId(String id, String organizationId, String userId);
    long countByOrganizationIdAndUserIdAndIsReadFalse(String organizationId, String userId);
}
