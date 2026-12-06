package com.cogniforge.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey key;
    private final Duration ttl;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.access-ttl}") Duration ttl) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.ttl = ttl;
    }

    /** The claim that names the session (refresh token family) an access token belongs to. */
    public static final String SESSION_CLAIM = "sid";

    /** A token tied to a session: revoking the session rejects it at once. */
    public String issue(User user, UUID sessionId) {
        return build(user, sessionId);
    }

    /** A token without a session, accepted until it expires. Kept for tests and older tokens. */
    public String issue(User user) {
        return build(user, null);
    }

    private String build(User user, UUID sessionId) {
        Instant now = Instant.now();
        var builder = Jwts.builder();
        if (sessionId != null) {
            builder.claim(SESSION_CLAIM, sessionId.toString());
        }
        return builder
                .subject(user.getEmail())
                .claim("role", user.getRole().getName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }

    // Throws JwtException if the token is invalid, expired, or tampered with.
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
