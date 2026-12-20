package com.deskdrop.organization;

import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface OrganizationMemberRepository extends MongoRepository<OrganizationMember, String> {
    List<OrganizationMember> findByUserIdOrderByCreatedAtAsc(String userId);
    List<OrganizationMember> findByOrganizationIdOrderByCreatedAtAsc(String organizationId);
    Optional<OrganizationMember> findByOrganizationIdAndUserId(String organizationId, String userId);
    Optional<OrganizationMember> findFirstByUserIdOrderByCreatedAtAsc(String userId);
    long countByOrganizationId(String organizationId);
    long countByOrganizationIdAndRole(String organizationId, String role);
    void deleteByOrganizationIdAndUserId(String organizationId, String userId);
}
