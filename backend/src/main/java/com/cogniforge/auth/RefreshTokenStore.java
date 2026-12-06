package com.cogniforge.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Refresh token rows. Callers pass hashes only, never raw tokens. */
@Repository
@RequiredArgsConstructor
class RefreshTokenStore {

    record Claimed(long userId, UUID familyId) {}

    private final JdbcTemplate jdbc;

    void insert(long userId, UUID familyId, String tokenHash, Instant expiresAt) {
        jdbc.update("insert into refresh_tokens (user_id, family_id, token_hash, expires_at) values (?, ?, ?, ?)",
                userId, familyId, tokenHash, Timestamp.from(expiresAt));
    }

    /**
     * Marks a live token as used, in one statement, so two concurrent requests cannot both claim it.
     * Empty if the token is unknown, already used, revoked or expired.
     */
    Optional<Claimed> claim(String tokenHash, Instant now) {
        return jdbc.query("""
                update refresh_tokens set used_at = ?
                 where token_hash = ? and used_at is null and revoked_at is null and expires_at > ?
                returning user_id, family_id""",
                (rs, i) -> new Claimed(rs.getLong("user_id"), rs.getObject("family_id", UUID.class)),
                Timestamp.from(now), tokenHash, Timestamp.from(now)).stream().findFirst();
    }

    /** The family of a token that was already used, if this hash belongs to one. */
    Optional<UUID> familyOfUsedToken(String tokenHash) {
        return jdbc.query("select family_id from refresh_tokens where token_hash = ? and used_at is not null",
                (rs, i) -> rs.getObject("family_id", UUID.class), tokenHash).stream().findFirst();
    }

    void revokeFamily(UUID familyId) {
        jdbc.update("update refresh_tokens set revoked_at = now() where family_id = ? and revoked_at is null", familyId);
    }

    /** Revokes the token's family; returns the session's user when a live session was ended. */
    Optional<Long> revokeFamilyOf(String tokenHash) {
        return jdbc.query("""
                update refresh_tokens set revoked_at = now()
                 where revoked_at is null
                   and family_id = (select family_id from refresh_tokens where token_hash = ?)
                returning user_id""", (rs, i) -> rs.getLong(1), tokenHash).stream().findFirst();
    }

    void revokeAllForUser(long userId) {
        jdbc.update("update refresh_tokens set revoked_at = now() where user_id = ? and revoked_at is null", userId);
    }

    /** A signed-in browser: one token family that still has a live token. */
    record LiveSession(UUID familyId, Instant signedInAt, Instant lastActiveAt, Instant expiresAt) {}

    /**
     * The user's live sessions, most recently active first. signedInAt is the oldest row still
     * stored for the family (expired rows are dropped at the next sign-in), lastActiveAt the newest.
     */
    List<LiveSession> liveSessions(long userId, Instant now) {
        return jdbc.query("""
                select family_id, min(created_at) as signed_in, max(created_at) as last_active, max(expires_at) as expires
                  from refresh_tokens
                 where user_id = ?
                 group by family_id
                having bool_or(used_at is null and revoked_at is null and expires_at > ?)
                 order by last_active desc""",
                (rs, i) -> new LiveSession(rs.getObject("family_id", UUID.class),
                        rs.getTimestamp("signed_in").toInstant(), rs.getTimestamp("last_active").toInstant(),
                        rs.getTimestamp("expires").toInstant()),
                userId, Timestamp.from(now));
    }

    /** The family of a token, if the hash is known and belongs to this user. */
    Optional<UUID> familyOf(String tokenHash, long userId) {
        return jdbc.query("select family_id from refresh_tokens where token_hash = ? and user_id = ?",
                (rs, i) -> rs.getObject("family_id", UUID.class), tokenHash, userId).stream().findFirst();
    }

    /** Revokes one of the user's families. False if it had no unrevoked token. */
    boolean revokeFamilyOfUser(UUID familyId, long userId) {
        return jdbc.update("update refresh_tokens set revoked_at = now() where family_id = ? and user_id = ? and revoked_at is null",
                familyId, userId) > 0;
    }

    /** Revokes every family of the user except the one given (the current browser). */
    void revokeAllForUserExcept(long userId, UUID keepFamilyId) {
        jdbc.update("update refresh_tokens set revoked_at = now() where user_id = ? and revoked_at is null and family_id <> ?",
                userId, keepFamilyId);
    }

    /** Rows past their expiry can no longer be used or reused, so they are dropped. */
    void deleteExpiredForUser(long userId, Instant now) {
        jdbc.update("delete from refresh_tokens where user_id = ? and expires_at < ?", userId, Timestamp.from(now));
    }
}
