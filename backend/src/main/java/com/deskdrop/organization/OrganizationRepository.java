package com.deskdrop.organization;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface OrganizationRepository extends MongoRepository<Organization, String> {
    Optional<Organization> findBySlugIgnoreCase(String slug);
    Optional<Organization> findFirstBySlugAndStatus(String slug, String status);
    Optional<Organization> findFirstByStatusOrderByCreatedAtAsc(String status);
    List<Organization> findAllByOrderByCreatedAtDesc();
    long countByStatus(String status);
}
