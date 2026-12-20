package com.deskdrop.resource;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface ResourceRepository extends MongoRepository<Resource, String> {
    List<Resource> findByOrganizationIdAndIsActiveTrueOrderByCategoryAscNameAsc(String organizationId);
    List<Resource> findByOrganizationIdOrderByCategoryAscNameAsc(String organizationId);
    Optional<Resource> findByIdAndOrganizationId(String id, String organizationId);
    long countByOrganizationIdAndIsActiveTrue(String organizationId);
    long countByOrganizationId(String organizationId);
}
