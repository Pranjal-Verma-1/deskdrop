package com.deskdrop.organization;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedQuotaLockContractTest {
    @Test void directMemberAddsAndInvitationAcceptanceShareOrganizationQuotaLock() throws Exception {
        String organizationController = Files.readString(Path.of("src/main/java/com/deskdrop/organization/OrganizationController.java"));
        String invitationController = Files.readString(Path.of("src/main/java/com/deskdrop/invitation/InvitationController.java"));
        assertTrue(organizationController.contains("OrganizationQuotaLock quotaLocks"));
        assertTrue(organizationController.contains("quotaLocks.withLock(tenant.organizationId()"));
        assertTrue(invitationController.contains("OrganizationQuotaLock quotaLocks"));
        assertTrue(invitationController.contains("quotaLocks.withLock(invitation.getOrganizationId()"));
    }
}
