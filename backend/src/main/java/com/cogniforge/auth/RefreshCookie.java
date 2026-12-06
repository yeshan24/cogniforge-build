package com.cogniforge.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Duration;

/**
 * The refresh token cookie: HttpOnly, SameSite=Strict, sent only to /api/auth (refresh and logout
 * both need it). Secure, except when the configured frontend is plain http on localhost.
 */
@Component
class RefreshCookie {

    static final String NAME = "cf_refresh";
    static final String PATH = "/api/auth";

    private final boolean secure;

    RefreshCookie(@Value("${app.cors.allowed-origin}") String frontendOrigin) {
        this.secure = !isLocalHttp(frontendOrigin);
    }

    static boolean isLocalHttp(String origin) {
        URI uri = URI.create(origin);
        String host = uri.getHost();
        return "http".equalsIgnoreCase(uri.getScheme())
                && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host));
    }

    void set(HttpServletResponse response, String token) {
        write(response, token, AuthService.REFRESH_TTL);
    }

    void clear(HttpServletResponse response) {
        write(response, "", Duration.ZERO);
    }

    private void write(HttpServletResponse response, String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
