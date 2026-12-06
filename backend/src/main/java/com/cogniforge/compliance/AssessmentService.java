package com.cogniforge.compliance;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.common.Paging;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class AssessmentService {

    public record ChecklistItemView(long id, long requirementId, String clauseRef, String title,
                                    String result, int evidenceCount) {}
    public record AssessmentSummary(long id, String title, String frameworkCode, String frameworkName,
                                    String createdByName, OffsetDateTime createdAt,
                                    int totalItems, int assessedItems, int failedItems) {}
    public record GapRegisterRow(long id, String description, String status, OffsetDateTime createdAt,
                                 long requirementId, String clauseRef, String requirementTitle,
                                 long assessmentId, String assessmentTitle,
                                 Long actionId, String actionStatus) {}
    public record AssessmentView(long id, String title, long frameworkId) {}
    public record GapView(long id, long checklistItemId, String description, String status) {}

    private final JdbcTemplate jdbc;

    private final AuditService audit;

    public AssessmentService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // Creates an assessment with one checklist item per requirement of the framework.
    @Transactional
    public long create(String title, long frameworkId, long createdBy) {
        List<Boolean> archived = jdbc.queryForList(
                "select archived_at is not null from frameworks where id = ?", Boolean.class, frameworkId);
        if (archived.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Framework does not exist");
        }
        if (archived.get(0)) {
            throw new ResponseStatusException(BAD_REQUEST, "This framework is archived.");
        }
        Long id = jdbc.queryForObject(
                "insert into assessments (title, framework_id, created_by) values (?, ?, ?) returning id",
                Long.class, title, frameworkId, createdBy);
        jdbc.update(
                "insert into checklist_items (assessment_id, requirement_id) " +
                "select ?, id from requirements where framework_id = ?",
                id, frameworkId);
        audit.record(AuditEventType.ASSESSMENT_CREATED, "assessment", id, title);
        return id;
    }

    public List<ChecklistItemView> checklist(long assessmentId) {
        requireAssessment(assessmentId);
        return jdbc.query("""
                select ci.id, ci.requirement_id, r.clause_ref, r.title,
                       coalesce(ci.result, 'NOT_ASSESSED') as result,
                       (select count(*) from evidence e
                        join control_requirement cr on cr.control_id = e.control_id
                        join controls c on c.id = cr.control_id and c.deleted_at is null
                        where cr.requirement_id = r.id) as evidence_count
                from checklist_items ci
                join requirements r on r.id = ci.requirement_id
                where ci.assessment_id = ?
                order by r.framework_id, r.sort_order, r.clause_ref
                """,
                (rs, n) -> new ChecklistItemView(
                        rs.getLong("id"), rs.getLong("requirement_id"),
                        rs.getString("clause_ref"), rs.getString("title"),
                        rs.getString("result"), rs.getInt("evidence_count")),
                assessmentId);
    }

    // Records a result. A FAIL opens exactly one gap; a later PASS resolves it.
    @Transactional
    public void record(long assessmentId, long checklistItemId, String result, long assessedBy) {
        if (!"PASS".equals(result) && !"FAIL".equals(result)) {
            throw new ResponseStatusException(BAD_REQUEST, "Result must be PASS or FAIL");
        }
        int rows = jdbc.update(
                "update checklist_items set result = ?, assessed_at = now(), assessed_by = ? " +
                "where id = ? and assessment_id = ?",
                result, assessedBy, checklistItemId, assessmentId);
        if (rows == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Checklist item not found in this assessment");
        }
        audit.record(AuditEventType.ASSESSMENT_RESULT_RECORDED, "checklist_item", checklistItemId,
                jdbc.queryForObject("select a.title || ' · ' || r.clause_ref from checklist_items ci " +
                        "join assessments a on a.id = ci.assessment_id join requirements r on r.id = ci.requirement_id " +
                        "where ci.id = ?", String.class, checklistItemId) + " → " + result);

        if ("FAIL".equals(result)) {
            try {
                jdbc.update(
                        "insert into compliance_gaps (checklist_item_id, description) values (?, ?)",
                        checklistItemId, "Requirement not met (checklist item " + checklistItemId + ")");
            } catch (DuplicateKeyException e) {
                // Already has an open gap for this item; nothing to add
            }
        } else {
            jdbc.update(
                    "update compliance_gaps set status = 'RESOLVED' " +
                    "where checklist_item_id = ? and status = 'OPEN'",
                    checklistItemId);
        }
    }

    public List<GapView> openGaps() {
        return jdbc.query(
                "select id, checklist_item_id, description, status from compliance_gaps where status = 'OPEN' order by id",
                (rs, n) -> new GapView(rs.getLong("id"), rs.getLong("checklist_item_id"),
                        rs.getString("description"), rs.getString("status")));
    }

    private static final String SUMMARY_SQL = """
            select a.id, a.title, f.code as framework_code, f.name as framework_name,
                   u.full_name as created_by_name, a.created_at,
                   count(ci.id) as total_items,
                   count(ci.result) as assessed_items,
                   count(ci.id) filter (where ci.result = 'FAIL') as failed_items
            from assessments a
            join frameworks f on f.id = a.framework_id
            join users u on u.id = a.created_by
            left join checklist_items ci on ci.assessment_id = a.id
            """;

    private static final String SUMMARY_GROUP = " group by a.id, f.code, f.name, u.full_name ";

    private static AssessmentSummary mapSummary(ResultSet rs) throws SQLException {
        return new AssessmentSummary(
                rs.getLong("id"), rs.getString("title"),
                rs.getString("framework_code"), rs.getString("framework_name"),
                rs.getString("created_by_name"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getInt("total_items"), rs.getInt("assessed_items"), rs.getInt("failed_items"));
    }

    // Newest first, with progress counts for the Compliance overview.
    public List<AssessmentSummary> list(Paging page) {
        return jdbc.query(SUMMARY_SQL + SUMMARY_GROUP + "order by a.created_at desc, a.id desc" + Paging.SQL,
                (rs, n) -> mapSummary(rs), page.args());
    }

    public AssessmentSummary get(long id) {
        List<AssessmentSummary> rows = jdbc.query(
                SUMMARY_SQL + "where a.id = ?" + SUMMARY_GROUP, (rs, n) -> mapSummary(rs), id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Assessment not found");
        }
        return rows.get(0);
    }

    // Every gap (open first) with its requirement, assessment and latest corrective action.
    public List<GapRegisterRow> gapRegister(Paging page) {
        return jdbc.query("""
                select g.id, g.description, g.status, g.created_at,
                       r.id as requirement_id, r.clause_ref, r.title as requirement_title,
                       a.id as assessment_id, a.title as assessment_title,
                       ca.id as action_id, ca.status as action_status
                from compliance_gaps g
                join checklist_items ci on ci.id = g.checklist_item_id
                join requirements r on r.id = ci.requirement_id
                join assessments a on a.id = ci.assessment_id
                left join lateral (
                    select id, status from corrective_actions
                    where gap_id = g.id order by created_at desc, id desc limit 1
                ) ca on true
                order by case when g.status = 'OPEN' then 0 else 1 end, g.id desc
                limit ? offset ?
                """,
                (rs, n) -> new GapRegisterRow(
                        rs.getLong("id"), rs.getString("description"), rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getLong("requirement_id"), rs.getString("clause_ref"), rs.getString("requirement_title"),
                        rs.getLong("assessment_id"), rs.getString("assessment_title"),
                        (Long) rs.getObject("action_id"), rs.getString("action_status")),
                page.args());
    }

    private void requireAssessment(long assessmentId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from assessments where id = ?", Integer.class, assessmentId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Assessment not found");
        }
    }
}
