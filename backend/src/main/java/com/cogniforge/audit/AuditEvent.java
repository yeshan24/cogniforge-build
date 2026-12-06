package com.cogniforge.audit;

import java.time.Instant;

/**
 * One audit record. The detail is a short human-readable note (a title, a code, a status change);
 * it must never hold a password, token, hash or file content.
 */
public record AuditEvent(Instant time, Long actorUserId, String actorRole, String actorName, String actorEmail,
                         AuditEventType type,
                         String targetType, String targetId, Outcome outcome, String detail) {

    public enum Outcome { SUCCESS, FAILURE }

    public static final int MAX_DETAIL = 300;

    public AuditEvent {
        if (type == null || outcome == null) throw new IllegalArgumentException("type and outcome are required");
        if (time == null) time = Instant.now();
        if (detail != null) {
            detail = detail.strip().replaceAll("\\s+", " ");
            if (detail.isEmpty()) detail = null;
            else if (detail.length() > MAX_DETAIL) detail = detail.substring(0, MAX_DETAIL - 1) + "…";
        }
    }
}
