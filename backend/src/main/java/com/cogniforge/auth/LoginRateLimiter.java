package com.cogniforge.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down password guessing. Failed logins are counted per account and per client address
 * in a sliding window; once either limit is reached, login answers 429 with Retry-After until
 * the oldest failure leaves the window. A successful login clears the account's count.
 * In memory, so the counts are per instance and reset on restart.
 */
@Component
public class LoginRateLimiter {

    private static final int PRUNE_THRESHOLD = 10_000;

    private final int maxPerAccount;
    private final int maxPerAddress;
    private final Duration window;
    private final Clock clock;
    private final String message;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    @Autowired
    public LoginRateLimiter(@Value("${app.auth.login-limit.max-failures-per-account:5}") int maxPerAccount,
                            @Value("${app.auth.login-limit.max-failures-per-address:20}") int maxPerAddress,
                            @Value("${app.auth.login-limit.window:PT15M}") Duration window) {
        this(maxPerAccount, maxPerAddress, window, Clock.systemUTC());
    }

    LoginRateLimiter(int maxPerAccount, int maxPerAddress, Duration window, Clock clock) {
        this(maxPerAccount, maxPerAddress, window, clock, "Too many sign-in attempts. Try again later.");
    }

    /** The same limiter with another 429 message, e.g. for password changes. */
    LoginRateLimiter(int maxPerAccount, int maxPerAddress, Duration window, Clock clock, String message) {
        this.maxPerAccount = maxPerAccount;
        this.maxPerAddress = maxPerAddress;
        this.window = window;
        this.clock = clock;
        this.message = message;
    }

    /** Throws 429 if this account or address has too many recent failures. */
    public void check(String address, String email) {
        long wait = Math.max(waitSeconds(accountKey(email), maxPerAccount), waitSeconds(addressKey(address), maxPerAddress));
        if (wait > 0) {
            throw new TooManyAttempts(wait, message);
        }
    }

    public void failed(String address, String email) {
        Instant now = clock.instant();
        record(accountKey(email), now);
        record(addressKey(address), now);
        if (failures.size() > PRUNE_THRESHOLD) {
            failures.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    expire(e.getValue(), now);
                    return e.getValue().isEmpty();
                }
            });
        }
    }

    public void succeeded(String email) {
        failures.remove(accountKey(email));
    }

    private void record(String key, Instant now) {
        Deque<Instant> times = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            expire(times, now);
            times.addLast(now);
        }
    }

    private long waitSeconds(String key, int max) {
        Deque<Instant> times = failures.get(key);
        if (times == null) return 0;
        Instant now = clock.instant();
        synchronized (times) {
            expire(times, now);
            if (times.size() < max) return 0;
            return Math.max(1, Duration.between(now, times.peekFirst().plus(window)).toSeconds());
        }
    }

    private void expire(Deque<Instant> times, Instant now) {
        Instant cutoff = now.minus(window);
        while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
            times.pollFirst();
        }
    }

    private static String accountKey(String email) {
        return "account:" + email.trim().toLowerCase(Locale.ROOT);
    }

    private static String addressKey(String address) {
        return "address:" + address;
    }

    /** 429 with a Retry-After header. The message does not say which limit was hit. */
    static final class TooManyAttempts extends ResponseStatusException {
        private final long retryAfterSeconds;

        TooManyAttempts(long retryAfterSeconds, String message) {
            super(HttpStatus.TOO_MANY_REQUESTS, message);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        @Override
        public HttpHeaders getHeaders() {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
            return headers;
        }
    }
}
