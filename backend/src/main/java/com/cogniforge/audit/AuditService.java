package com.cogniforge.audit;

import com.cogniforge.audit.AuditEvent.Outcome;
import com.cogniforge.common.Paging;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the append-only audit trail and reads it back. There is deliberately no method that
 * changes or removes an event. Inside a transaction the event joins it, so it is kept only if
 * the change it describes is committed.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger("audit");

    /** Who acted. Name and email are copied onto the event, so later account changes do not rewrite it. */
    public record Actor(Long userId, String role, String name, String email) {
        public static final Actor NONE = new Actor(null, null, null, null);
    }

    public record AuditEntry(long id, OffsetDateTime time, Long actorUserId, String actorName, String actorEmail,
                             String actorRole,
                             String eventType, String targetType, String targetId, String outcome, String detail) {}

    public record Filter(String eventType, Long actorUserId, Instant from, Instant to, String search) {}

    private final JdbcTemplate jdbc;

    public AuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A successful action by the signed-in user. */
    public void record(AuditEventType type, String targetType, Object targetId, String detail) {
        record(currentActor(), type, targetType, targetId, Outcome.SUCCESS, detail);
    }

    public void record(Actor actor, AuditEventType type, String targetType, Object targetId,
                       Outcome outcome, String detail) {
        record(new AuditEvent(Instant.now(), actor.userId(), actor.role(), actor.name(), actor.email(), type, targetType,
                targetId == null ? null : String.valueOf(targetId), outcome, detail));
    }

    public void record(AuditEvent e) {
        Long id = jdbc.queryForObject("""
                insert into audit_events (occurred_at, actor_user_id, actor_role, actor_name, actor_email,
                                          event_type, target_type, target_id, outcome, detail)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id""", Long.class,
                Timestamp.from(e.time()), e.actorUserId(), e.actorRole(), e.actorName(), e.actorEmail(),
                e.type().code(), e.targetType(),
                e.targetId(), e.outcome().name(), e.detail());
        // The application log carries no personal data: no actor id, no detail, no user ids.
        // The event id leads to the full record for those allowed to read it.
        boolean personTarget = "user".equals(e.targetType()) || "session".equals(e.targetType());
        log.info("audit event={} type={} outcome={} role={} target={}{}", id, e.type().code(), e.outcome(),
                e.actorRole() == null ? "-" : e.actorRole(),
                e.targetType() == null ? "-" : e.targetType(),
                e.targetId() == null || personTarget ? "" : ":" + e.targetId());
    }

    /** The signed-in user as an actor, or nobody when there is no signed-in user. */
    public Actor currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) return Actor.NONE;
        return actorByEmail(auth.getName());
    }

    public Actor actorByEmail(String email) {
        return jdbc.query("""
                select u.id, r.name, u.full_name, u.email from users u join roles r on r.id = u.role_id
                where lower(u.email) = lower(?)""", this::actor, email)
                .stream().findFirst().orElse(Actor.NONE);
    }

    public Actor actorById(long userId) {
        return jdbc.query("select u.id, r.name, u.full_name, u.email from users u join roles r on r.id = u.role_id " +
                        "where u.id = ?", this::actor, userId)
                .stream().findFirst().orElse(new Actor(userId, null, null, null));
    }

    private Actor actor(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Actor(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4));
    }

    /** Newest first. */
    public List<AuditEntry> list(Filter f, Paging page) {
        StringBuilder sql = new StringBuilder("""
                select a.id, a.occurred_at, a.actor_user_id, a.actor_name, a.actor_email, a.actor_role,
                       a.event_type, a.target_type, a.target_id, a.outcome, a.detail
                from audit_events a
                where true""");
        List<Object> args = new ArrayList<>();
        if (f.eventType() != null) {
            sql.append(" and a.event_type = ?");
            args.add(f.eventType());
        }
        if (f.actorUserId() != null) {
            sql.append(" and a.actor_user_id = ?");
            args.add(f.actorUserId());
        }
        if (f.from() != null) {
            sql.append(" and a.occurred_at >= ?");
            args.add(Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            sql.append(" and a.occurred_at < ?");
            args.add(Timestamp.from(f.to()));
        }
        if (f.search() != null) {
            sql.append(" ").append("""
                     and (a.detail ilike ? escape '\\' or a.event_type ilike ? escape '\\'
                          or a.target_type ilike ? escape '\\' or a.target_id ilike ? escape '\\'
                          or a.actor_name ilike ? escape '\\')""");
            String like = "%" + f.search().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            for (int i = 0; i < 5; i++) args.add(like);
        }
        sql.append(" order by a.occurred_at desc, a.id desc").append(Paging.SQL);
        return jdbc.query(sql.toString(), (rs, n) -> {
            long actor = rs.getLong("actor_user_id");
            return new AuditEntry(rs.getLong("id"), rs.getObject("occurred_at", OffsetDateTime.class),
                    rs.wasNull() ? null : actor, rs.getString("actor_name"), rs.getString("actor_email"),
                    rs.getString("actor_role"),
                    rs.getString("event_type"), rs.getString("target_type"), rs.getString("target_id"),
                    rs.getString("outcome"), rs.getString("detail"));
        }, page.args(args.toArray()));
    }
}
