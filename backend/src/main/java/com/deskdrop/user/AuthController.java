package com.deskdrop.user;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMember;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.security.JwtService;
import com.deskdrop.tenant.TenantResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;
    private final PasswordEncoder passwords;
    private final JwtService jwt;

    @Value("${app.legacy-workspace-auto-join:true}")
    private boolean legacyWorkspaceAutoJoin = true;

    public AuthController(UserRepository users, OrganizationRepository organizations,
                          OrganizationMemberRepository memberships, PasswordEncoder passwords, JwtService jwt) {
        this.users = users; this.organizations = organizations; this.memberships = memberships;
        this.passwords = passwords; this.jwt = jwt;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody Map<String, Object> body) {
        String name = string(body, "name");
        String email = normalize(string(body, "email"));
        String password = string(body, "password");
        String confirmPassword = string(body, "confirmPassword");
        String organizationName = string(body, "organizationName");
        if (name == null || name.isBlank() || email == null || password == null || password.isBlank())
            throw ApiException.badRequest("Please provide name, email, and password");
        if (!legacyWorkspaceAutoJoin && (organizationName == null || organizationName.isBlank()))
            throw ApiException.badRequest("Workspace name is required");
        if (confirmPassword != null && !password.equals(confirmPassword)) throw ApiException.badRequest("Passwords do not match");
        if (!EMAIL.matcher(email).matches()) throw ApiException.badRequest("Please provide a valid email address");
        List<String> errors = PasswordRules.errors(password);
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, String.join(". ", errors));
        if (users.existsByEmailIgnoreCase(email)) throw ApiException.badRequest("An employee with this email already exists");

        User user = new User();
        user.setName(name.trim()); user.setEmail(email); user.setPassword(passwords.encode(password)); user.setRole("EMPLOYEE");
        user = users.save(user);

        Organization linkedOrganization = null;
        boolean createdOrganization = false;
        try {
            if (organizationName != null && !organizationName.isBlank()) {
                Organization org = new Organization();
                org.setName(organizationName.trim()); org.setSlug(uniqueSlug(organizationName)); org.setOwner(user.getId());
                org.setPlan("FREE"); org.setStatus("ACTIVE");
                org.getSettings().setTimezone("UTC");
                linkedOrganization = organizations.save(org);
                createdOrganization = true;
                addMembership(linkedOrganization.getId(), user.getId(), "OWNER");
            } else {
                linkedOrganization = organizations.findFirstBySlugAndStatus("deskdrop-hq", "ACTIVE")
                        .or(() -> organizations.findFirstByStatusOrderByCreatedAtAsc("ACTIVE")).orElse(null);
                if (linkedOrganization != null) addMembership(linkedOrganization.getId(), user.getId(), "MEMBER");
            }
        } catch (RuntimeException registrationFailure) {
            // Mongo multi-document transactions require a replica set. Compensate explicitly so
            // standalone local MongoDB and replica-set deployments both avoid orphaned accounts.
            if (linkedOrganization != null) {
                try {
                    memberships.findByOrganizationIdAndUserId(linkedOrganization.getId(), user.getId())
                            .ifPresent(memberships::delete);
                } catch (RuntimeException cleanupFailure) {
                    registrationFailure.addSuppressed(cleanupFailure);
                }
                if (createdOrganization) {
                    try {
                        organizations.deleteById(linkedOrganization.getId());
                    } catch (RuntimeException cleanupFailure) {
                        registrationFailure.addSuppressed(cleanupFailure);
                    }
                }
            }
            try {
                users.deleteById(user.getId());
            } catch (RuntimeException cleanupFailure) {
                registrationFailure.addSuppressed(cleanupFailure);
            }
            throw registrationFailure;
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                "Employee account created successfully", authPayload(user, true)));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        String email = normalize(string(body, "email"));
        String password = string(body, "password");
        if (email == null || password == null) throw ApiException.badRequest("Please provide email and password");
        User user = users.findByEmailIgnoreCase(email).orElseThrow(() -> ApiException.unauthorized("Invalid email or password"));
        if (!passwords.matches(password, user.getPassword())) throw ApiException.unauthorized("Invalid email or password");
        return ApiResponse.ok(authPayload(user, true));
    }

    @GetMapping("/me")
    public Map<String, Object> me(@org.springframework.security.core.annotation.AuthenticationPrincipal DeskDropPrincipal principal) {
        User user = users.findById(principal.id()).orElseThrow(() -> ApiException.notFound("User not found"));
        return ApiResponse.ok(authPayload(user, false));
    }

    @PatchMapping("/profile")
    public Map<String, Object> updateProfile(@org.springframework.security.core.annotation.AuthenticationPrincipal DeskDropPrincipal principal,
                                             @RequestBody Map<String, Object> body) {
        User user = users.findById(principal.id()).orElseThrow(() -> ApiException.notFound("User not found"));
        if (body.containsKey("name")) {
            String name = string(body, "name");
            if (name == null || name.isBlank()) throw ApiException.badRequest("Name cannot be empty");
            if (name.trim().length() > 100) throw ApiException.badRequest("Name cannot exceed 100 characters");
            user.setName(name.trim());
        }
        if (body.containsKey("phone")) {
            String phone = string(body, "phone");
            if (phone == null || phone.length() > 30) throw ApiException.badRequest("Invalid phone format");
            user.setPhone(phone.trim());
        }
        if (body.containsKey("department")) {
            String department = string(body, "department");
            if (department == null || department.length() > 100) throw ApiException.badRequest("Invalid department");
            user.setDepartment(department.trim());
        }
        User saved = users.save(user);
        return ApiResponse.ok("Profile updated successfully", ApiResponse.map("user", saved));
    }

    public Map<String, Object> authPayload(User user, boolean includeToken) {
        List<Map<String, Object>> orgs = new ArrayList<>();
        for (OrganizationMember membership : memberships.findByUserIdOrderByCreatedAtAsc(user.getId())) {
            Organization org = organizations.findById(membership.getOrganizationId()).orElse(null);
            if (org == null || !"ACTIVE".equals(org.getStatus())) continue;
            orgs.add(ApiResponse.map("_id", org.getId(), "name", org.getName(), "slug", org.getSlug(),
                    "plan", org.getPlan(), "role", membership.getRole()));
        }
        Map<String, Object> result = ApiResponse.map("user", user, "organizations", orgs,
                "activeOrganization", orgs.isEmpty() ? null : orgs.get(0));
        if (includeToken) result.put("token", jwt.generate(user.getId(), user.getRole()));
        return result;
    }

    public void addMembership(String orgId, String userId, String role) {
        if (memberships.findByOrganizationIdAndUserId(orgId, userId).isEmpty()) {
            OrganizationMember m = new OrganizationMember();
            m.setOrganizationId(orgId); m.setUserId(userId); m.setRole(role); m.setJoinedAt(Instant.now());
            memberships.save(m);
        }
    }

    public String uniqueSlug(String name) {
        String base = TenantResolver.slugify(name);
        if (base.isBlank()) base = "workspace";
        String candidate = base;
        int i = 2;
        while (organizations.findBySlugIgnoreCase(candidate).isPresent()) candidate = base + "-" + i++;
        return candidate;
    }

    private static String string(Map<String, Object> body, String key) {
        Object value = body.get(key); return value == null ? null : value.toString();
    }
    private static String normalize(String value) { return value == null ? null : value.toLowerCase(Locale.ROOT).trim(); }
}
