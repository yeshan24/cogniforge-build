package com.cogniforge.auth;

import com.cogniforge.audit.AuditEvent;
import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.auth.AuthDtos.ChangePasswordRequest;
import com.cogniforge.auth.AuthDtos.ProfileView;
import com.cogniforge.auth.AuthDtos.SessionView;
import com.cogniforge.auth.AuthDtos.UpdateProfileRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

/**
 * The signed-in user's own profile, password and sessions. Under /api/auth so the browser sends
 * the refresh cookie, which tells which session is the current one. Needs a valid access token.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accounts;
    private final PasswordChangeRateLimiter rateLimiter;
    private final RefreshCookie refreshCookie;
    private final AuditService audit;

    @GetMapping("/me")
    public ProfileView me(Principal principal) {
        return accounts.profile(principal.getName());
    }

    @PutMapping("/me")
    public ProfileView updateMe(@Valid @RequestBody UpdateProfileRequest request, Principal principal) {
        return accounts.updateProfile(principal.getName(), request.fullName());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request, Principal principal,
                               @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken,
                               HttpServletRequest http) {
        String email = principal.getName();
        String address = http.getRemoteAddr();
        rateLimiter.check(address, email);
        try {
            accounts.changePassword(email, request.currentPassword(), request.newPassword(), refreshToken);
            rateLimiter.succeeded(email);
        } catch (AccountService.WrongPassword e) {
            rateLimiter.failed(address, email);
            AuditService.Actor actor = audit.currentActor();
            audit.record(actor, AuditEventType.PASSWORD_CHANGED, "user", actor.userId(),
                    AuditEvent.Outcome.FAILURE, "Current password incorrect");
            throw e;
        }
    }

    @GetMapping("/sessions")
    public List<SessionView> sessions(Principal principal,
                                      @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
        return accounts.sessions(principal.getName(), refreshToken);
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeSession(@PathVariable String id, Principal principal) {
        accounts.revokeSession(principal.getName(), id);
    }

    /** Signs out every browser, this one included. Access tokens already issued last until they expire. */
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll(Principal principal, HttpServletResponse response) {
        accounts.logoutAll(principal.getName());
        refreshCookie.clear(response);
    }
}
