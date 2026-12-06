package com.cogniforge.auth;

import com.cogniforge.audit.AuditEvent.Outcome;
import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;
import com.cogniforge.audit.AuditService.Actor;
import com.cogniforge.common.OffsetPage;
import com.cogniforge.common.Paging;
import com.cogniforge.auth.AuthDtos.AdminUserView;
import com.cogniforge.auth.AuthDtos.CreateUserRequest;
import com.cogniforge.auth.AuthDtos.InvitationResponse;
import com.cogniforge.auth.AuthDtos.LoginResponse;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

@Service
public class AuthService {

    private static final Duration INVITE_TTL = Duration.ofHours(72);
    static final Duration REFRESH_TTL = Duration.ofDays(7);
    private static final String GENERIC_LOGIN_ERROR = "Invalid email or password";

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final RefreshTokenStore refreshTokens;
    private final AuditService audit;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(UserRepository users, RoleRepository roles,
                       PasswordEncoder encoder, JwtService jwtService, RefreshTokenStore refreshTokens,
                       AuditService audit) {
        this.audit = audit;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.refreshTokens = refreshTokens;
        // Used when the email is unknown, so unknown and wrong-password cases take similar time.
        this.dummyHash = encoder.encode(Base64.getEncoder().encodeToString(random.generateSeed(16)));
    }

    /** What the controller sends back: the JSON body, and the raw refresh token for the cookie. */
    public record Session(LoginResponse body, String refreshToken) {}

    @Transactional
    public Session login(String email, String password) {
        User user = users.findByEmailIgnoreCase(email).orElse(null);
        String hashToCheck = (user != null && user.getPasswordHash() != null)
                ? user.getPasswordHash()
                : dummyHash;
        boolean passwordMatches = encoder.matches(password, hashToCheck);

        if (user == null || user.getStatus() != UserStatus.ACTIVE || !passwordMatches) {
            throw new ResponseStatusException(UNAUTHORIZED, GENERIC_LOGIN_ERROR);
        }
        Instant now = Instant.now();
        refreshTokens.deleteExpiredForUser(user.getId(), now);
        Session session = newSession(user, UUID.randomUUID(), now);
        audit.record(actorOf(user), AuditEventType.LOGIN_SUCCEEDED,
                "user", user.getId(), Outcome.SUCCESS, null);
        return session;
    }

    /**
     * Records a failed sign-in. Called outside the login transaction, which rolls back. The email
     * is kept only when it names an existing account; whatever else was typed is never stored.
     */
    public void recordLoginFailure(String email, String reason) {
        User user = email == null ? null : users.findByEmailIgnoreCase(email.trim()).orElse(null);
        audit.record(Actor.NONE, AuditEventType.LOGIN_FAILED, user == null ? null : "user",
                user == null ? null : user.getId(), Outcome.FAILURE,
                (user == null ? "Unknown account" : user.getEmail()) + " · " + reason);
    }

    /**
     * Rotates a refresh token. Empty if it is unknown, expired, revoked or already used, or the
     * user is no longer active. A used token coming back revokes its whole family. Failures return
     * empty rather than throw, so those revocations are committed.
     */
    @Transactional
    public Optional<Session> refresh(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        String hash = sha256(rawToken);
        Instant now = Instant.now();
        Optional<RefreshTokenStore.Claimed> claimed = refreshTokens.claim(hash, now);
        if (claimed.isEmpty()) {
            refreshTokens.familyOfUsedToken(hash).ifPresent(refreshTokens::revokeFamily);
            return Optional.empty();
        }
        User user = users.findById(claimed.get().userId()).orElse(null);
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            refreshTokens.revokeFamily(claimed.get().familyId());
            return Optional.empty();
        }
        return Optional.of(newSession(user, claimed.get().familyId(), now));
    }

    /** Revokes the token's family. Unknown or empty tokens are ignored. */
    @Transactional
    public void logout(String rawToken) {
        if (rawToken != null && !rawToken.isBlank()) {
            refreshTokens.revokeFamilyOf(sha256(rawToken)).ifPresent(userId -> audit.record(
                    audit.actorById(userId), AuditEventType.LOGOUT, "user", userId, Outcome.SUCCESS, null));
        }
    }

    private Session newSession(User user, UUID familyId, Instant now) {
        String refreshToken = newToken();
        refreshTokens.insert(user.getId(), familyId, sha256(refreshToken), now.plus(REFRESH_TTL));
        LoginResponse body = new LoginResponse(jwtService.issue(user, familyId), "Bearer", user.getRole().getName(), user.getFullName());
        return new Session(body, refreshToken);
    }

    @Transactional
    public InvitationResponse invite(CreateUserRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ResponseStatusException(CONFLICT, "User already exists");
        }
        Role role = roles.findByName(request.role())
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Unknown role"));

        String token = newToken();
        Instant expiresAt = Instant.now().plus(INVITE_TTL);

        User user = new User();
        user.setEmail(email);
        user.setFullName(request.fullName().trim());
        user.setRole(role);
        user.setStatus(UserStatus.INVITED);
        user.setInvitationTokenHash(sha256(token));
        user.setInvitationExpiresAt(expiresAt);
        users.save(user);
        audit.record(AuditEventType.USER_INVITED, "user", user.getId(), user.getFullName() + " as " + role.getName());
        audit.record(AuditEventType.ROLE_ASSIGNED, "user", user.getId(), user.getFullName() + " → " + role.getName());

        return new InvitationResponse(email, token, expiresAt);
    }

    @Transactional
    public void activate(String token, String password) {
        ResponseStatusException invalid =
                new ResponseStatusException(BAD_REQUEST, "Invitation is invalid or has expired");

        User user = users.findByInvitationTokenHash(sha256(token)).orElseThrow(() -> invalid);
        if (user.getStatus() != UserStatus.INVITED
                || user.getInvitationExpiresAt() == null
                || user.getInvitationExpiresAt().isBefore(Instant.now())) {
            throw invalid;
        }

        user.setPasswordHash(encoder.encode(password));
        user.setStatus(UserStatus.ACTIVE);
        user.setInvitationTokenHash(null);   // single use
        user.setInvitationExpiresAt(null);
        audit.record(actorOf(user), AuditEventType.USER_ACTIVATED, "user",
                user.getId(), Outcome.SUCCESS, user.getFullName() + " · invitation accepted");
    }

    @Transactional(readOnly = true)
    public List<AdminUserView> listUsers(Paging page) {
        return users.findAll(new OffsetPage(page, Sort.by("fullName", "id"))).stream().map(AdminUserView::of).toList();
    }

    @Transactional
    public AdminUserView deactivate(long id, String actingEmail) {
        User user = users.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "User not found"));
        if (user.getEmail().equalsIgnoreCase(actingEmail)) {
            throw new ResponseStatusException(CONFLICT, "You cannot deactivate your own account");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ResponseStatusException(CONFLICT, "User is already inactive");
        }
        user.setStatus(UserStatus.DISABLED);
        user.setInvitationTokenHash(null);   // an open invitation stops working too
        user.setInvitationExpiresAt(null);
        refreshTokens.revokeAllForUser(user.getId());   // signed-in sessions end at the next refresh
        audit.record(AuditEventType.USER_DEACTIVATED, "user", user.getId(), user.getFullName());
        return AdminUserView.of(user);
    }

    @Transactional
    public AdminUserView reactivate(long id) {
        User user = users.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "User not found"));
        if (user.getStatus() != UserStatus.DISABLED) {
            throw new ResponseStatusException(CONFLICT, "Only inactive users can be activated");
        }
        if (user.getPasswordHash() == null) {
            throw new ResponseStatusException(CONFLICT, "User never accepted the invitation; invite them again");
        }
        user.setStatus(UserStatus.ACTIVE);
        audit.record(AuditEventType.USER_ACTIVATED, "user", user.getId(), user.getFullName() + " · reactivated");
        return AdminUserView.of(user);
    }

    private static Actor actorOf(User user) {
        return new Actor(user.getId(), user.getRole().getName(), user.getFullName(), user.getEmail());
    }

    private String newToken() {
        byte[] bytes = new byte[32];   // 256 bits of randomness
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
