package com.deskdrop.booking;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends MongoRepository<Booking, String> {
    List<Booking> findByOrganizationIdAndUserIdOrderByStartTimeDesc(String organizationId, String userId);
    List<Booking> findByOrganizationIdAndResourceIdAndStatusInAndEndTimeAfterOrderByStartTimeAsc(
            String organizationId, String resourceId, Collection<String> statuses, Instant endTime);
    List<Booking> findByOrganizationIdAndResourceIdOrderByStartTimeDesc(String organizationId, String resourceId);
    List<Booking> findByOrganizationIdAndResourceIdAndStatusIn(
            String organizationId, String resourceId, Collection<String> statuses);
    List<Booking> findByOrganizationIdAndResourceIdAndStatusInAndStartTimeLessThanAndEndTimeGreaterThan(
            String organizationId, String resourceId, Collection<String> statuses, Instant startBefore, Instant endAfter);
    List<Booking> findByOrganizationIdAndStatusInAndStartTimeBeforeAndEndTimeAfter(
            String organizationId, Collection<String> statuses, Instant startBefore, Instant endAfter);
    List<Booking> findByOrganizationIdOrderByStartTimeDesc(String organizationId);
    List<Booking> findByOrganizationIdAndUserIdAndStatusOrderByStartTimeDesc(String organizationId, String userId, String status);
    Optional<Booking> findByIdAndOrganizationId(String id, String organizationId);
    long countByOrganizationId(String organizationId);
    long countByOrganizationIdAndStatus(String organizationId, String status);
}
