package com.cogniforge.auth;

import com.cogniforge.auth.AuthDtos.ActivateRequest;
import com.cogniforge.auth.AuthDtos.LoginRequest;
import com.cogniforge.auth.AuthDtos.LoginResponse;
import jakarta.servlet.http.HttpServletRequest;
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

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        // The direct client address. Behind a reverse proxy, set server.forward-headers-strategy.
        String address = http.getRemoteAddr();
        rateLimiter.check(address, request.email());
        try {
            LoginResponse response = authService.login(request.email(), request.password());
            rateLimiter.succeeded(request.email());
            return response;
        } catch (ResponseStatusException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                rateLimiter.failed(address, request.email());
            }
            throw e;
        }
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@Valid @RequestBody ActivateRequest request) {
        authService.activate(request.token(), request.password());
    }
}
