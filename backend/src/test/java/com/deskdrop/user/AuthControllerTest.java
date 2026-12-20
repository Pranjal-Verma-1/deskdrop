package com.deskdrop.user;

import com.deskdrop.api.ApiException;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AuthControllerTest {
    @Test
    void strictRegistrationRequiresWorkspaceBeforeWritingUser() {
        UserRepository users = mock(UserRepository.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        AuthController controller = new AuthController(users, organizations, null, null, null);
        ReflectionTestUtils.setField(controller, "legacyWorkspaceAutoJoin", false);

        ApiException error = assertThrows(ApiException.class, () -> controller.register(Map.of(
                "name", "New User", "email", "new@example.test", "password", "ValidPass@123")));

        assertEquals("Workspace name is required", error.getMessage());
        verifyNoInteractions(users, organizations);
    }

    @Test
    void profileUpdateReturnsFrontendExpectedNestedUser() {
        UserRepository users = mock(UserRepository.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        OrganizationMemberRepository memberships = mock(OrganizationMemberRepository.class);
        PasswordEncoder passwords = mock(PasswordEncoder.class);
        User user = new User();
        user.setId("507f1f77bcf86cd799439011");
        user.setName("Before");
        user.setEmail("person@example.com");
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(users.save(user)).thenReturn(user);

        AuthController controller = new AuthController(users, organizations, memberships, passwords, null);
        Map<String, Object> response = controller.updateProfile(
                new DeskDropPrincipal(user.getId(), user.getEmail(), "EMPLOYEE"),
                Map.of("name", "After"));

        assertEquals(Boolean.TRUE, response.get("success"));
        Map<?, ?> data = (Map<?, ?>) response.get("data");
        assertNotNull(data.get("user"));
        assertEquals("After", ((User) data.get("user")).getName());
    }

    @Test
    void registrationCleansUpUserAndNewOrganizationWhenMembershipCreationFails() {
        UserRepository users = mock(UserRepository.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        OrganizationMemberRepository memberships = mock(OrganizationMemberRepository.class);
        PasswordEncoder passwords = mock(PasswordEncoder.class);
        when(users.existsByEmailIgnoreCase("person@example.com")).thenReturn(false);
        when(passwords.encode("DeskDrop#2026")).thenReturn("hashed");
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId("507f1f77bcf86cd799439011");
            return user;
        });
        when(organizations.findBySlugIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(organizations.save(any(Organization.class))).thenAnswer(invocation -> {
            Organization org = invocation.getArgument(0);
            org.setId("507f1f77bcf86cd799439012");
            return org;
        });
        when(memberships.findByOrganizationIdAndUserId(anyString(), anyString())).thenReturn(Optional.empty());
        when(memberships.save(any())).thenThrow(new IllegalStateException("simulated membership failure"));

        AuthController controller = new AuthController(users, organizations, memberships, passwords, null);
        assertThrows(IllegalStateException.class, () -> controller.register(Map.of(
                "name", "Person", "email", "person@example.com", "password", "DeskDrop#2026",
                "organizationName", "Example Workspace")));

        verify(organizations).deleteById("507f1f77bcf86cd799439012");
        verify(users).deleteById("507f1f77bcf86cd799439011");
    }
}
