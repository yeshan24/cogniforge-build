package com.cogniforge.actions;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.common.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Corrective actions raised from open compliance gaps.
@Service
public class ActionService {

    public record ActionView(long id, long gapId, String title, String description,
                             Long assigneeId, LocalDate dueDate, String status) {}

    // List and detail rows: joined with gap, requirement and user names for the Actions screens.
    public record ActionDetail(long id, long gapId, String gapDescription, String clauseRef,
                               String title, String description, Long assigneeId, String assigneeName,
                               LocalDate dueDate, String status, boolean overdue,
                               OffsetDateTime createdAt, String createdByName, OffsetDateTime completedAt) {}

    private static final String DETAIL_SELECT = """
            select a.id, a.gap_id, g.description as gap_description, r.clause_ref,
                   a.title, a.description, a.assignee_id, u.full_name as assignee_name,
                   a.due_date, a.status, (a.status <> 'DONE' and a.due_date < current_date) as overdue,
                   a.created_at, c.full_name as created_by_name, a.completed_at
            from corrective_actions a
            join compliance_gaps g on g.id = a.gap_id
            join checklist_items ci on ci.id = g.checklist_item_id
            join requirements r on r.id = ci.requirement_id
            join users c on c.id = a.created_by
            left join users u on u.id = a.assignee_id
            """;

    private static final RowMapper<ActionDetail> DETAIL_ROW = (rs, i) -> new ActionDetail(
            rs.getLong("id"),
            rs.getLong("gap_id"),
            rs.getString("gap_description"),
            rs.getString("clause_ref"),
            rs.getString("title"),
            rs.getString("description"),
            (Long) rs.getObject("assignee_id"),
            rs.getString("assignee_name"),
            rs.getObject("due_date", LocalDate.class),
            rs.getString("status"),
            rs.getBoolean("overdue"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getString("created_by_name"),
            rs.getObject("completed_at", OffsetDateTime.class));

    private static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "DONE");

    private final JdbcTemplate jdbc;

    private final AuditService audit;

    public ActionService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional
    public long create(long gapId, String title, String description,
                       Long assigneeId, LocalDate dueDate, long createdBy) {
        List<String> gap = jdbc.queryForList(
                "select status from compliance_gaps where id = ?", String.class, gapId);
        if (gap.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Gap not found");
        }
        if (!"OPEN".equals(gap.get(0))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gap is already resolved");
        }
        if (dueDate.isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Due date cannot be in the past");
        }
        if (assigneeId != null) {
            Integer n = jdbc.queryForObject(
                    "select count(*) from users where id = ?", Integer.class, assigneeId);
            if (n == null || n == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee not found");
            }
        }
        Long id = jdbc.queryForObject(
                "insert into corrective_actions (gap_id, title, description, assignee_id, due_date, created_by) " +
                "values (?, ?, ?, ?, ?, ?) returning id",
                Long.class, gapId, title, description, assigneeId, dueDate, createdBy);
        audit.record(AuditEventType.ACTION_CREATED, "action", id, title);
        return id == null ? 0 : id;
    }

    public List<ActionView> forGap(long gapId) {
        return jdbc.query(
                "select id, gap_id, title, description, assignee_id, due_date, status " +
                "from corrective_actions where gap_id = ? order by id",
                (rs, i) -> new ActionView(
                        rs.getLong("id"),
                        rs.getLong("gap_id"),
                        rs.getString("title"),
                        rs.getString("description"),
                        (Long) rs.getObject("assignee_id"),
                        rs.getObject("due_date", LocalDate.class),
                        rs.getString("status")),
                gapId);
    }

    // All actions, or only those assigned to one user when assigneeId is given.
    public List<ActionDetail> list(Long assigneeId, Paging page) {
        if (assigneeId == null) {
            return jdbc.query(DETAIL_SELECT + " order by a.due_date, a.id" + Paging.SQL, DETAIL_ROW, page.args());
        }
        return jdbc.query(DETAIL_SELECT + " where a.assignee_id = ? order by a.due_date, a.id" + Paging.SQL,
                DETAIL_ROW, page.args(assigneeId));
    }

    public ActionDetail get(long id) {
        List<ActionDetail> rows = jdbc.query(DETAIL_SELECT + " where a.id = ?", DETAIL_ROW, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Action not found");
        }
        return rows.get(0);
    }

    // OPEN -> IN_PROGRESS -> DONE (OPEN -> DONE also allowed). DONE is final.
    // When the last action of a gap is DONE, the gap becomes RESOLVED.
    @Transactional
    public void updateStatus(long id, String newStatus) {
        if (!STATUSES.contains(newStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select status, gap_id from corrective_actions where id = ?", id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Action not found");
        }
        String current = (String) rows.get(0).get("status");
        long gapId = ((Number) rows.get(0).get("gap_id")).longValue();

        boolean allowed = ("OPEN".equals(current) && ("IN_PROGRESS".equals(newStatus) || "DONE".equals(newStatus)))
                || ("IN_PROGRESS".equals(current) && "DONE".equals(newStatus));
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot change status from " + current + " to " + newStatus);
        }

        if ("DONE".equals(newStatus)) {
            jdbc.update("update corrective_actions set status = 'DONE', completed_at = now() where id = ?", id);
            Integer remaining = jdbc.queryForObject(
                    "select count(*) from corrective_actions where gap_id = ? and status <> 'DONE'",
                    Integer.class, gapId);
            if (remaining != null && remaining == 0) {
                jdbc.update("update compliance_gaps set status = 'RESOLVED' where id = ?", gapId);
            }
        } else {
            jdbc.update("update corrective_actions set status = ? where id = ?", newStatus, id);
        }
        audit.record(AuditEventType.ACTION_STATUS_CHANGED, "action", id,
                jdbc.queryForObject("select title from corrective_actions where id = ?", String.class, id)
                        + " · " + current + " → " + newStatus);
    }
}
