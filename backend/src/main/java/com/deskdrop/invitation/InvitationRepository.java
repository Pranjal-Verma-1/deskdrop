package com.deskdrop.invitation;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface InvitationRepository extends MongoRepository<Invitation, String> {
    Optional<Invitation> findByTokenHash(String tokenHash);
    List<Invitation> findByOrganizationIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(String organizationId, String status, Instant now);
    List<Invitation> findByOrganizationIdAndEmailAndStatus(String organizationId, String email, String status);
}
