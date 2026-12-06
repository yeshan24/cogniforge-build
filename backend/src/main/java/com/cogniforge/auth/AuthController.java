package com.cogniforge.auth;

import com.cogniforge.auth.AuthDtos.ActivateRequest;
import com.cogniforge.auth.AuthDtos.LoginRequest;
import com.cogniforge.auth.AuthDtos.LoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final LoginRateLimiter rateLimiter;
    private final RefreshCookie refreshCookie;

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http,
                               HttpServletResponse response) {
        // The direct client address. Behind a reverse proxy, set server.forward-headers-strategy.
        String address = http.getRemoteAddr();
        try {
            rateLimiter.check(address, request.email());
        } catch (ResponseStatusException e) {
            authService.recordLoginFailure(request.email(), "too many attempts");
            throw e;
        }
        try {
            AuthService.Session session = authService.login(request.email(), request.password());
            rateLimiter.succeeded(request.email());
            refreshCookie.set(response, session.refreshToken());
            return session.body();
        } catch (ResponseStatusException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                rateLimiter.failed(address, request.email());
                authService.recordLoginFailure(request.email(), "invalid credentials");
            }
            throw e;
        }
    }

    /** Swaps the refresh cookie for a new one and a new access token. */
    @PostMapping("/refresh")
    public LoginResponse refresh(@CookieValue(name = RefreshCookie.NAME, required = false) String token,
                                 HttpServletResponse response) {
        return authService.refresh(token)
                .map(session -> {
                    refreshCookie.set(response, session.refreshToken());
                    return session.body();
                })
                .orElseThrow(() -> {
                    refreshCookie.clear(response);
                    return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired. Sign in again.");
                });
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@CookieValue(name = RefreshCookie.NAME, required = false) String token,
                       HttpServletResponse response) {
        authService.logout(token);
        refreshCookie.clear(response);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@Valid @RequestBody ActivateRequest request) {
        authService.activate(request.token(), request.password());
    }
}
