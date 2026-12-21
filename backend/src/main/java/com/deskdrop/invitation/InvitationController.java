package com.deskdrop.invitation;

import com.deskdrop.api.ApiException;
import com.deskdrop.api.ApiResponse;
import com.deskdrop.api.MongoIds;
import com.deskdrop.organization.Organization;
import com.deskdrop.organization.OrganizationMember;
import com.deskdrop.organization.OrganizationMemberRepository;
import com.deskdrop.organization.OrganizationRepository;
import com.deskdrop.security.DeskDropPrincipal;
import com.deskdrop.resource.OrganizationQuotaLock;
import com.deskdrop.tenant.TenantContext;
import com.deskdrop.tenant.TenantResolver;
import com.deskdrop.user.AuthController;
import com.deskdrop.user.PasswordRules;
import com.deskdrop.user.User;
import com.deskdrop.user.UserRepository;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Invitation endpoints shared by the current React frontend. Raw invitation tokens are only returned in explicit development preview mode. */
@RestController
public class InvitationController {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final List<String> INVITATION_ROLES = List.of("ADMIN", "MEMBER");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final InvitationRepository invitations;
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository memberships;
    private final UserRepository users;
    private final TenantResolver tenants;
    private final PasswordEncoder passwords;
    private final AuthController auth;
    private final JavaMailSender mailSender;
    private final MongoTemplate mongo;
    private final OrganizationQuotaLock quotaLocks;
    private final String frontendUrl;
    private final String smtpHost;
    private final String smtpUser;
    private final String smtpPass;
    private final String smtpFrom;
    private final boolean previewEnabled;
    private final int expiresDays;

    public InvitationController(InvitationRepository invitations, OrganizationRepository organizations,
            OrganizationMemberRepository memberships, UserRepository users, TenantResolver tenants,
            PasswordEncoder passwords, AuthController auth, JavaMailSender mailSender, MongoTemplate mongo, OrganizationQuotaLock quotaLocks,
            @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${spring.mail.username:}") String smtpUser,
            @Value("${spring.mail.password:}") String smtpPass,
            @Value("${app.invitation.from:no-reply@deskdrop.local}") String smtpFrom,
            @Value("${app.invitation.preview-enabled:false}") boolean previewEnabled,
            @Value("${app.invitation.expires-days:7}") int expiresDays) {
        this.invitations = invitations;
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.tenants = tenants;
        this.passwords = passwords;
        this.auth = auth;
        this.mailSender = mailSender;
        this.mongo = mongo;
        this.quotaLocks = quotaLocks;
        this.frontendUrl = stripTrailingSlash(frontendUrl);
        this.smtpHost = smtpHost;
        this.smtpUser = smtpUser;
        this.smtpPass = smtpPass;
        this.smtpFrom = smtpFrom;
        this.previewEnabled = previewEnabled;
        this.expiresDays = Math.max(1, Math.min(expiresDays, 30));
    }

    @PostMapping("/api/organizations/current/invitations")
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId,
            @RequestBody Map<String, Object> body) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        requireAdmin(tenant);
        String email = text(body, "email");
        if (email == null || email.isBlank()) throw ApiException.badRequest("Recipient email address is required");
        email = email.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) throw ApiException.badRequest("Please provide a valid recipient email address");
        String role = text(body, "role") == null ? "MEMBER" : text(body, "role").toUpperCase(Locale.ROOT);
        if (!INVITATION_ROLES.contains(role)) throw ApiException.badRequest("Invitations can only be issued for ADMIN or MEMBER roles");

        String delivery = text(body, "delivery");
        boolean shareLink = "LINK".equalsIgnoreCase(delivery);
        if (delivery != null && !shareLink && !"EMAIL".equalsIgnoreCase(delivery))
            throw ApiException.badRequest("Invalid invitation delivery method");
        if (!shareLink && !isMailConfigured() && !previewEnabled)
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Email delivery is not configured. Choose Copy invite link instead.");

        User existingUser = users.findByEmailIgnoreCase(email).orElse(null);
        if (existingUser != null && memberships.findByOrganizationIdAndUserId(tenant.organizationId(), existingUser.getId()).isPresent()) {
            throw ApiException.badRequest("User " + email + " is already a member of this workspace");
        }
        long count = memberships.countByOrganizationId(tenant.organizationId());
        if (count >= 15) throw new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_LIMIT_EXCEEDED",
                "Free plan limit reached: Maximum 15 members allowed per organization.");

        // Supersede older pending invitations for the same tenant/email before inserting the new token.
        invitations.findByOrganizationIdAndEmailAndStatus(tenant.organizationId(), email, "PENDING")
                .forEach(previous -> { previous.setStatus("REVOKED"); invitations.save(previous); });

        String rawToken = randomToken();
        Invitation invitation = new Invitation();
        invitation.setOrganizationId(tenant.organizationId());
        invitation.setEmail(email);
        invitation.setRole(role);
        invitation.setTokenHash(sha256(rawToken));
        invitation.setInvitedBy(principal.id());
        invitation.setStatus("PENDING");
        invitation.setExpiresAt(Instant.now().plus(expiresDays, ChronoUnit.DAYS));
        invitation = invitations.save(invitation);

        String invitationUrl = frontendUrl + "/invitations/accept?token=" + rawToken;
        if (shareLink) {
            String shareUrl = frontendUrl + "/invitations/accept#token=" + rawToken;
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                    "Invitation link created", ApiResponse.map("invitation", publicInvitation(invitation, null),
                            "deliveryMethod", "LINK", "invitationUrl", shareUrl)));
        }
        if (isMailConfigured()) {
            try {
                Organization org = tenant.organization();
                User inviter = users.findById(principal.id()).orElse(null);
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(smtpFrom);
                message.setTo(email);
                message.setSubject("You are invited to " + org.getName() + " on DeskDrop");
                message.setText("Hello,\n\n" + (inviter == null ? "A workspace administrator" : inviter.getName())
                        + " invited you to join " + org.getName() + " as " + role + ".\n\nAccept the invitation: "
                        + invitationUrl + "\n\nThis invitation expires in " + expiresDays + " days.\n\nDeskDrop");
                mailSender.send(message);
                return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                        "Invitation email sent to " + email,
                        ApiResponse.map("invitation", publicInvitation(invitation, null), "deliveryMethod", "EMAIL")));
            } catch (Exception deliveryError) {
                invitations.deleteById(invitation.getId());
                throw new ApiException(HttpStatus.BAD_GATEWAY,
                        "Failed to deliver invitation email. Please verify SMTP settings.");
            }
        }
        if (previewEnabled) {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                    "Invitation created in development preview mode",
                    ApiResponse.map("invitation", publicInvitation(invitation, null), "deliveryMethod", "DEV_PREVIEW",
                            "invitationUrl", invitationUrl, "token", rawToken)));
        }
        invitations.deleteById(invitation.getId());
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "Email service is not configured. Configure SMTP credentials or enable development-only invitation preview.");
    }

    @GetMapping("/api/organizations/current/invitations")
    public Map<String, Object> list(@AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, false);
        requireAdmin(tenant);
        List<Map<String, Object>> result = invitations
                .findByOrganizationIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(tenant.organizationId(), "PENDING", Instant.now())
                .stream().map(inv -> publicInvitation(inv, users.findById(inv.getInvitedBy()).orElse(null))).toList();
        return ApiResponse.list(result, result.size());
    }

    @DeleteMapping("/api/organizations/current/invitations/{id}")
    public Map<String, Object> revoke(@PathVariable String id, @AuthenticationPrincipal DeskDropPrincipal principal,
            @RequestHeader(value = "x-organization-id", required = false) String orgId) {
        TenantContext tenant = tenants.resolve(principal, orgId, true);
        requireAdmin(tenant);
        MongoIds.requireValid(id, "invitation");
        Invitation invitation = invitations.findById(id)
                .filter(value -> tenant.organizationId().equals(value.getOrganizationId()))
                .orElseThrow(() -> ApiException.notFound("Invitation not found"));
        invitation.setStatus("REVOKED");
        invitations.save(invitation);
        return ApiResponse.ok("Invitation for " + invitation.getEmail() + " has been revoked", null);
    }

    @GetMapping("/api/invitations/verify")
    public Map<String, Object> verify(@RequestParam(required = false) String token,
                                      @RequestParam(required = false) String email) {
        if (token == null || token.isBlank()) throw ApiException.badRequest("Invitation token is required");
        Invitation invitation = invitations.findByTokenHash(sha256(token.trim()))
                .orElseThrow(() -> ApiException.notFound("Invalid or nonexistent invitation link"));
        if (!"PENDING".equals(invitation.getStatus()))
            throw ApiException.badRequest("This invitation has already been " + invitation.getStatus().toLowerCase(Locale.ROOT));
        if (invitation.getExpiresAt() == null || Instant.now().isAfter(invitation.getExpiresAt())) {
            invitation.setStatus("EXPIRED"); invitations.save(invitation);
            throw ApiException.badRequest("This invitation has expired");
        }
        if (email != null && !invitation.getEmail().equalsIgnoreCase(email.trim()))
            throw ApiException.badRequest("The email in the invitation link does not match the token");
        Organization org = organizations.findById(invitation.getOrganizationId()).orElse(null);
        if (org == null || !"ACTIVE".equals(org.getStatus()))
            throw ApiException.badRequest("The workspace associated with this invitation is inactive or no longer exists");
        User inviter = users.findById(invitation.getInvitedBy()).orElse(null);
        boolean userExists = users.existsByEmailIgnoreCase(invitation.getEmail());
        return ApiResponse.ok(ApiResponse.map("organization", ApiResponse.map("_id", org.getId(), "name", org.getName(), "slug", org.getSlug()),
                "role", invitation.getRole(), "email", invitation.getEmail(),
                "invitedBy", inviter == null ? null : ApiResponse.map("name", inviter.getName(), "email", inviter.getEmail()),
                "expiresAt", invitation.getExpiresAt(), "userExists", userExists));
    }

    @PostMapping("/api/invitations/accept")
    public Map<String, Object> accept(@AuthenticationPrincipal DeskDropPrincipal principal,
                                      @RequestBody Map<String, Object> body) {
        String token = text(body, "token");
        if (token == null || token.isBlank()) throw ApiException.badRequest("Invitation token is required");
        Invitation invitation = invitations.findByTokenHash(sha256(token.trim()))
                .orElseThrow(() -> ApiException.notFound("Invalid invitation token"));
        Organization org = organizations.findById(invitation.getOrganizationId()).orElse(null);
        validatePending(invitation, org);

        User targetUser;
        boolean newUser = false;
        if (principal != null) {
            targetUser = users.findById(principal.id()).orElseThrow(() -> ApiException.unauthorized("User account not found"));
            if (!targetUser.getEmail().equalsIgnoreCase(invitation.getEmail()))
                throw ApiException.forbidden("This invitation was issued to " + invitation.getEmail() + ", but you are signed in as " + targetUser.getEmail());
        } else {
            targetUser = users.findByEmailIgnoreCase(invitation.getEmail()).orElse(null);
            String password = text(body, "password");
            if (targetUser != null) {
                if (password == null || !passwords.matches(password, targetUser.getPassword()))
                    throw ApiException.unauthorized("An account with this email already exists. Please enter the correct password.");
            } else {
                String name = text(body, "name");
                String confirm = text(body, "confirmPassword");
                if (name == null || name.isBlank() || password == null || password.isBlank())
                    throw ApiException.badRequest("Please provide your full name and password to complete registration");
                if (confirm != null && !password.equals(confirm)) throw ApiException.badRequest("Passwords do not match");
                List<String> errors = PasswordRules.errors(password);
                if (!errors.isEmpty()) throw ApiException.badRequest(String.join(". ", errors));
                targetUser = new User();
                targetUser.setName(name.trim()); targetUser.setEmail(invitation.getEmail());
                targetUser.setPassword(passwords.encode(password)); targetUser.setRole("EMPLOYEE");
                newUser = true;
            }
        }

        final User candidateUser = targetUser;
        final boolean createUser = newUser;
        return quotaLocks.withLock(invitation.getOrganizationId(), () -> {
            Invitation current = invitations.findById(invitation.getId())
                    .orElseThrow(() -> ApiException.notFound("Invitation not found"));
            Organization currentOrg = organizations.findById(current.getOrganizationId()).orElse(null);
            validatePending(current, currentOrg);
            if (!createUser && memberships.findByOrganizationIdAndUserId(current.getOrganizationId(), candidateUser.getId()).isPresent())
                throw ApiException.badRequest("User is already a member of this workspace");
            long memberCount = memberships.countByOrganizationId(current.getOrganizationId());
            if (memberCount >= 15) throw new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_LIMIT_EXCEEDED",
                    "Free plan limit reached: Maximum 15 members allowed per organization.");

            User savedUser = createUser ? users.save(candidateUser) : candidateUser;
            OrganizationMember membership = new OrganizationMember();
            membership.setOrganizationId(current.getOrganizationId());
            membership.setUserId(savedUser.getId());
            membership.setRole(current.getRole());
            membership.setJoinedAt(Instant.now());
            boolean membershipSaved = false;
            try {
                memberships.save(membership);
                membershipSaved = true;
                Query q = Query.query(Criteria.where("_id").is(current.getId())
                        .and("status").is("PENDING").and("expiresAt").gt(Instant.now()));
                Update u = new Update().set("status", "ACCEPTED")
                        .set("acceptedAt", Instant.now()).set("acceptedBy", savedUser.getId());
                Invitation updated = mongo.findAndModify(q, u,
                        FindAndModifyOptions.options().returnNew(true), Invitation.class);
                if (updated == null) throw ApiException.conflict("INVITATION_ALREADY_USED",
                        "This invitation has already been processed or has expired");
            } catch (RuntimeException ex) {
                // Compensate both writes when a standalone MongoDB deployment cannot use transactions.
                if (membershipSaved) memberships.deleteByOrganizationIdAndUserId(current.getOrganizationId(), savedUser.getId());
                if (createUser && savedUser.getId() != null) users.delete(savedUser);
                throw ex;
            }

            Map<String, Object> authPayload = auth.authPayload(savedUser, true);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> orgs = (List<Map<String, Object>>) authPayload.get("organizations");
            Map<String, Object> activeOrg = orgs.stream()
                    .filter(item -> current.getOrganizationId().equals(String.valueOf(item.get("_id"))))
                    .findFirst().orElse(orgs.isEmpty() ? null : orgs.get(0));
            return ApiResponse.ok("Successfully joined " + currentOrg.getName() + "!", ApiResponse.map(
                    "user", savedUser, "token", authPayload.get("token"), "membership", membership,
                    "organizations", orgs, "activeOrganization", activeOrg));
        });
    }

    private void validatePending(Invitation invitation, Organization org) {
        if (!"PENDING".equals(invitation.getStatus()))
            throw ApiException.badRequest("This invitation is no longer valid (status: " + invitation.getStatus().toLowerCase(Locale.ROOT) + ")");
        if (invitation.getExpiresAt() == null || Instant.now().isAfter(invitation.getExpiresAt())) {
            invitation.setStatus("EXPIRED"); invitations.save(invitation);
            throw ApiException.badRequest("This invitation has expired");
        }
        if (org == null || !"ACTIVE".equals(org.getStatus())) throw ApiException.badRequest("The workspace is no longer active");
    }

    private boolean isMailConfigured() {
        return smtpHost != null && !smtpHost.isBlank() && !smtpHost.equalsIgnoreCase("localhost")
                && smtpUser != null && !smtpUser.isBlank() && smtpPass != null && !smtpPass.isBlank();
    }

    private static Map<String, Object> publicInvitation(Invitation invitation, User invitedBy) {
        return ApiResponse.map("_id", invitation.getId(), "organizationId", invitation.getOrganizationId(),
                "email", invitation.getEmail(), "role", invitation.getRole(), "status", invitation.getStatus(),
                "expiresAt", invitation.getExpiresAt(), "invitedBy", invitedBy == null ? invitation.getInvitedBy()
                        : ApiResponse.map("_id", invitedBy.getId(), "name", invitedBy.getName(), "email", invitedBy.getEmail()),
                "createdAt", invitation.getCreatedAt(), "updatedAt", invitation.getUpdatedAt());
    }

    private static void requireAdmin(TenantContext tenant) {
        if (!tenant.admin()) throw ApiException.forbidden("Access denied: Organization admin or owner role required");
    }
    private static String randomToken() { byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes); return HexFormat.of().formatHex(bytes); }
    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException("SHA-256 is unavailable", ex); }
    }
    private static String text(Map<String, Object> body, String key) { Object value = body.get(key); return value == null ? null : value.toString(); }
    private static String stripTrailingSlash(String value) { return value == null ? "http://localhost:5173" : value.replaceAll("/+$", ""); }
}
