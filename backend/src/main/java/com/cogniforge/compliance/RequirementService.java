package com.cogniforge.compliance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class RequirementService {

    // domainRef/domainName: the group the Compliance screen shows (NIST Function or a custom domain;
    // both null for ISO, whose domain comes from the clause ref).
    public record RequirementStatusView(long id, String clauseRef, String title,
                                        int controlCount, int effectiveControls, String status,
                                        String domainRef, String domainName) {}
    public record MappedControl(long id, String code, String name, String status,
                                int evidenceApproved, int evidenceTotal) {}
    public record Finding(long checklistItemId, long assessmentId, String assessmentTitle,
                          String result, OffsetDateTime assessedAt, String assessedByName) {}
    public record RequirementGap(long id, String description, OffsetDateTime createdAt, Long actionId) {}
    public record RequirementDetail(long id, String clauseRef, String title,
                                    String frameworkCode, String frameworkName, String frameworkVersion,
                                    String status, int coverage, OffsetDateTime lastAssessedAt,
                                    List<MappedControl> controls, List<Finding> findings,
                                    List<RequirementGap> openGaps) {}

    // Shared columns: mapped controls, the latest recorded result and whether a gap is open.
    private static final String STATUS_SQL = """
            select r.id, r.clause_ref, r.title, f.code as framework_code, f.name as framework_name,
                   f.version as framework_version,
                   coalesce(p.ref, s.ref) as domain_ref,
                   coalesce(p.name, s.name, r.domain) as domain_name,
                   count(c.id) as control_count,
                   count(c.id) filter (where c.status = 'EFFECTIVE') as effective_count,
                   (select ci.result from checklist_items ci
                    where ci.requirement_id = r.id and ci.result is not null
                    order by ci.assessed_at desc, ci.id desc limit 1) as latest_result,
                   (select max(ci.assessed_at) from checklist_items ci
                    where ci.requirement_id = r.id) as last_assessed_at,
                   exists (select 1 from compliance_gaps g
                           join checklist_items ci on ci.id = g.checklist_item_id
                           where ci.requirement_id = r.id and g.status = 'OPEN') as open_gap
            from requirements r
            join frameworks f on f.id = r.framework_id
            left join framework_sections s on s.id = r.section_id
            left join framework_sections p on p.id = s.parent_id
            left join control_requirement cr on cr.requirement_id = r.id
            left join controls c on c.id = cr.control_id and c.deleted_at is null
            """;

    private static final String STATUS_GROUP = " group by r.id, f.code, f.name, f.version, s.ref, s.name, p.ref, p.name ";

    private final JdbcTemplate jdbc;

    public RequirementService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // An open gap or a failed result is a GAP. A pass is COVERED only when every mapped control is effective.
    static String status(boolean openGap, String latestResult, int controls, int effective) {
        if (openGap || "FAIL".equals(latestResult)) return "GAP";
        if ("PASS".equals(latestResult)) {
            return controls > 0 && effective == controls ? "COVERED" : "PARTIAL";
        }
        return "NOT_ASSESSED";
    }

    public List<RequirementStatusView> list(String frameworkCode) {
        return jdbc.query(STATUS_SQL + "where f.code = ?" + STATUS_GROUP +
                        "order by r.framework_id, r.sort_order, r.clause_ref",
                (rs, n) -> {
                    int controls = rs.getInt("control_count");
                    int effective = rs.getInt("effective_count");
                    return new RequirementStatusView(
                            rs.getLong("id"), rs.getString("clause_ref"), rs.getString("title"),
                            controls, effective,
                            status(rs.getBoolean("open_gap"), rs.getString("latest_result"), controls, effective),
                            rs.getString("domain_ref"), rs.getString("domain_name"));
                },
                frameworkCode);
    }

    public RequirementDetail get(long id) {
        List<RequirementDetail> rows = jdbc.query(STATUS_SQL + "where r.id = ?" + STATUS_GROUP,
                (rs, n) -> {
                    int controls = rs.getInt("control_count");
                    int effective = rs.getInt("effective_count");
                    return new RequirementDetail(
                            rs.getLong("id"), rs.getString("clause_ref"), rs.getString("title"),
                            rs.getString("framework_code"), rs.getString("framework_name"),
                            rs.getString("framework_version"),
                            status(rs.getBoolean("open_gap"), rs.getString("latest_result"), controls, effective),
                            controls == 0 ? 0 : Math.round(effective * 100f / controls),
                            rs.getObject("last_assessed_at", OffsetDateTime.class),
                            controls(id), findings(id), openGaps(id));
                },
                id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Requirement not found");
        }
        return rows.get(0);
    }

    private List<MappedControl> controls(long requirementId) {
        return jdbc.query("""
                select c.id, c.code, c.name, c.status,
                       count(e.id) filter (where e.review_status = 'APPROVED') as evidence_approved,
                       count(e.id) as evidence_total
                from control_requirement cr
                join controls c on c.id = cr.control_id and c.deleted_at is null
                left join evidence e on e.control_id = c.id
                where cr.requirement_id = ?
                group by c.id, c.code, c.name, c.status
                order by c.code
                """,
                (rs, n) -> new MappedControl(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("status"), rs.getInt("evidence_approved"), rs.getInt("evidence_total")),
                requirementId);
    }

    private List<Finding> findings(long requirementId) {
        return jdbc.query("""
                select ci.id, a.id as assessment_id, a.title as assessment_title, ci.result,
                       ci.assessed_at, u.full_name as assessed_by_name
                from checklist_items ci
                join assessments a on a.id = ci.assessment_id
                left join users u on u.id = ci.assessed_by
                where ci.requirement_id = ? and ci.result is not null
                order by ci.assessed_at desc, ci.id desc
                """,
                (rs, n) -> new Finding(rs.getLong("id"), rs.getLong("assessment_id"),
                        rs.getString("assessment_title"), rs.getString("result"),
                        rs.getObject("assessed_at", OffsetDateTime.class), rs.getString("assessed_by_name")),
                requirementId);
    }

    private List<RequirementGap> openGaps(long requirementId) {
        return jdbc.query("""
                select g.id, g.description, g.created_at,
                       (select ca.id from corrective_actions ca where ca.gap_id = g.id
                        order by ca.created_at desc, ca.id desc limit 1) as action_id
                from compliance_gaps g
                join checklist_items ci on ci.id = g.checklist_item_id
                where ci.requirement_id = ? and g.status = 'OPEN'
                order by g.id
                """,
                (rs, n) -> new RequirementGap(rs.getLong("id"), rs.getString("description"),
                        rs.getObject("created_at", OffsetDateTime.class), (Long) rs.getObject("action_id")),
                requirementId);
    }
}
