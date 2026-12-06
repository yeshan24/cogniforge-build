package com.cogniforge.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Limits wrong current-password attempts on the password change, per account and per address,
 * so a stolen access token cannot be used to guess the password. Same sliding window as sign-in,
 * with its own counts and message.
 */
@Component
public class PasswordChangeRateLimiter {

    private final LoginRateLimiter delegate;

    public PasswordChangeRateLimiter(
            @Value("${app.auth.password-change-limit.max-failures-per-account:5}") int maxPerAccount,
            @Value("${app.auth.password-change-limit.max-failures-per-address:20}") int maxPerAddress,
            @Value("${app.auth.password-change-limit.window:PT15M}") Duration window) {
        this.delegate = new LoginRateLimiter(maxPerAccount, maxPerAddress, window, Clock.systemUTC(),
                "Too many password change attempts. Try again later.");
    }

    public void check(String address, String email) {
        delegate.check(address, email);
    }

    public void failed(String address, String email) {
        delegate.failed(address, email);
    }

    public void succeeded(String email) {
        delegate.succeeded(email);
    }
}
