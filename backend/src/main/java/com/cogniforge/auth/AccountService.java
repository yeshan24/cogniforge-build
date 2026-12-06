package com.cogniforge.auth;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.auth.AuthDtos.ProfileView;
import com.cogniforge.auth.AuthDtos.SessionView;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

/**
 * The signed-in user's own account: profile, password and sessions. Every method takes the
 * email of the authenticated principal, so a user can only ever touch their own rows.
 */
@Service
public class AccountService {

    /** Thrown when the current password is wrong; the controller counts it for rate limiting. */
    static final class WrongPassword extends ResponseStatusException {
        WrongPassword() {
            // 400, not 401: a 401 makes the browser client treat the session as ended.
            super(BAD_REQUEST, "Current password is incorrect");
        }
    }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final RefreshTokenStore refreshTokens;
    private final AuditService audit;

    public AccountService(UserRepository users, PasswordEncoder encoder, RefreshTokenStore refreshTokens,
                          AuditService audit) {
        this.audit = audit;
        this.users = users;
        this.encoder = encoder;
        this.refreshTokens = refreshTokens;
    }

    @Transactional(readOnly = true)
    public ProfileView profile(String email) {
        return ProfileView.of(activeUser(email));
    }

    @Transactional
    public ProfileView updateProfile(String email, String fullName) {
        User user = activeUser(email);
        user.setFullName(fullName.trim());
        return ProfileView.of(user);
    }

    /**
     * Changes the password after checking the current one, then revokes every other session.
     * The browser that made the change (identified by its refresh cookie) stays signed in.
     */
    @Transactional
    public void changePassword(String email, String currentPassword, String newPassword, String rawRefreshToken) {
        User user = activeUser(email);
        if (user.getPasswordHash() == null || !encoder.matches(currentPassword, user.getPasswordHash())) {
            throw new WrongPassword();
        }
        if (encoder.matches(newPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(BAD_REQUEST, "New password must be different from the current one");
        }
        user.setPasswordHash(encoder.encode(newPassword));
        currentFamily(user, rawRefreshToken).ifPresentOrElse(
                family -> refreshTokens.revokeAllForUserExcept(user.getId(), family),
                () -> refreshTokens.revokeAllForUser(user.getId()));
        audit.record(AuditEventType.PASSWORD_CHANGED, "user", user.getId(), "Other sessions signed out");
    }

    @Transactional(readOnly = true)
    public List<SessionView> sessions(String email, String rawRefreshToken) {
        User user = activeUser(email);
        UUID current = currentFamily(user, rawRefreshToken).orElse(null);
        return refreshTokens.liveSessions(user.getId(), Instant.now()).stream()
                .map(s -> new SessionView(s.familyId().toString(), s.signedInAt(), s.lastActiveAt(),
                        s.expiresAt(), s.familyId().equals(current)))
                .toList();
    }

    @Transactional
    public void revokeSession(String email, String sessionId) {
        User user = activeUser(email);
        UUID family;
        try {
            family = UUID.fromString(sessionId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(NOT_FOUND, "Session not found");
        }
        if (!refreshTokens.revokeFamilyOfUser(family, user.getId())) {
            throw new ResponseStatusException(NOT_FOUND, "Session not found");
        }
        audit.record(AuditEventType.SESSION_REVOKED, "session", family, null);
    }

    @Transactional
    public void logoutAll(String email) {
        User user = activeUser(email);
        refreshTokens.revokeAllForUser(user.getId());
        audit.record(AuditEventType.LOGOUT_ALL, "user", user.getId(), "All sessions signed out");
    }

    private Optional<UUID> currentFamily(User user, String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return Optional.empty();
        return refreshTokens.familyOf(AuthService.sha256(rawRefreshToken), user.getId());
    }

    private User activeUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED));
    }
}
