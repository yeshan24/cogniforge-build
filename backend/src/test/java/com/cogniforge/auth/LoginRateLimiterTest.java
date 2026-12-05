package com.cogniforge.auth;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    /** A clock the test can move forward. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void blocksAtTheLimitAndReleasesWhenTheWindowPasses() {
        TestClock clock = new TestClock();
        LoginRateLimiter limiter = new LoginRateLimiter(3, 100, Duration.ofMinutes(15), clock);
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.check("1.1.1.1", "a@example.com")).doesNotThrowAnyException();
            limiter.failed("1.1.1.1", "a@example.com");
        }
        assertThatThrownBy(() -> limiter.check("1.1.1.1", "A@Example.com "))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    assertThat(rse.getStatusCode().value()).isEqualTo(429);
                    assertThat(rse.getHeaders().getFirst("Retry-After")).isEqualTo("900");
                });
        clock.now = clock.now.plus(Duration.ofMinutes(15));
        assertThatCode(() -> limiter.check("1.1.1.1", "a@example.com")).doesNotThrowAnyException();
    }
}
