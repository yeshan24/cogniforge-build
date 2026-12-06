package com.cogniforge.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * The per-request check behind every access token, in one query: the user must exist and be
 * active, and when the token names a session, that session must still have an unrevoked,
 * unexpired refresh token. Role and status come from the database, so changes apply at once.
 */
@Repository
class AccessTokenLookup {

    record Principal(String email, String role) {}

    private static final String USER = """
            select u.email, r.name as role
              from users u join roles r on r.id = u.role_id
             where upper(u.email) = upper(?) and u.status = 'ACTIVE'""";

    // Uses idx_refresh_tokens_family.
    private static final String USER_WITH_LIVE_SESSION = USER + """
               and exists (select 1 from refresh_tokens t
                            where t.family_id = ? and t.user_id = u.id
                              and t.revoked_at is null and t.expires_at > now())""";

    private static final RowMapper<Principal> MAPPER =
            (rs, i) -> new Principal(rs.getString("email"), rs.getString("role"));

    private final JdbcTemplate jdbc;

    AccessTokenLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Empty if the user is unknown or inactive, or the session was revoked or has expired. */
    Optional<Principal> find(String email, UUID sessionId) {
        return (sessionId == null
                ? jdbc.query(USER, MAPPER, email)
                : jdbc.query(USER_WITH_LIVE_SESSION, MAPPER, email, sessionId))
                .stream().findFirst();
    }
}
