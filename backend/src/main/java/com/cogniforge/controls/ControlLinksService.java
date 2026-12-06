package com.cogniforge.controls;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

// Policies and corrective actions related to one control, for the detail screen.
@Service
public class ControlLinksService {

    public record LinkedPolicy(long id, String title, String version, String status) {}

    public record LinkedAction(long id, String title, String status) {}

    public record ControlLinks(List<LinkedPolicy> policies, List<LinkedAction> actions) {}

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    private final AuditService audit;

    public ControlLinksService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public ControlLinks links(long controlId) {
        requireControl(controlId);
        // Status and version come from the policy's newest version.
        List<LinkedPolicy> policies = jdbc.query("""
                select p.id, p.title, v.version_label, v.status
                from policy_control pc
                join policies p on p.id = pc.policy_id
                left join lateral (
                    select version_label, status from policy_versions
                    where policy_id = p.id order by id desc limit 1
                ) v on true
                where pc.control_id = ?
                order by p.title
                """,
                (rs, n) -> new LinkedPolicy(rs.getLong("id"), rs.getString("title"),
                        rs.getString("version_label"), rs.getString("status")),
                controlId);
        // Actions reach a control through: action -> gap -> checklist item -> requirement <- control.
        List<LinkedAction> actions = jdbc.query("""
                select distinct a.id, a.title, a.status
                from corrective_actions a
                join compliance_gaps g on g.id = a.gap_id
                join checklist_items ci on ci.id = g.checklist_item_id
                join control_requirement cr on cr.requirement_id = ci.requirement_id
                where cr.control_id = ?
                order by a.id
                """,
                (rs, n) -> new LinkedAction(rs.getLong("id"), rs.getString("title"), rs.getString("status")),
                controlId);
        return new ControlLinks(policies, actions);
    }

    // Replaces the policies linked to this control. An empty list clears them.
    @Transactional
    public ControlLinks replacePolicies(long controlId, List<Long> policyIds) {
        requireControl(controlId);
        Set<Long> ids = new LinkedHashSet<>(policyIds);
        if (!ids.isEmpty()) {
            Integer found = named.queryForObject(
                    "select count(*) from policies where id in (:ids)",
                    new MapSqlParameterSource("ids", ids), Integer.class);
            if (found == null || found != ids.size()) {
                throw new ResponseStatusException(BAD_REQUEST, "One or more policy IDs do not exist");
            }
        }
        jdbc.update("delete from policy_control where control_id = ?", controlId);
        if (!ids.isEmpty()) {
            List<Object[]> rows = new ArrayList<>();
            for (Long policyId : ids) {
                rows.add(new Object[] { policyId, controlId });
            }
            jdbc.batchUpdate("insert into policy_control (policy_id, control_id) values (?, ?)", rows);
        }
        audit.record(AuditEventType.MAPPING_SAVED, "control", controlId,
                jdbc.queryForObject("select code from controls where id = ?", String.class, controlId)
                        + " · " + ids.size() + " linked polic" + (ids.size() == 1 ? "y" : "ies"));
        return links(controlId);
    }

    private void requireControl(long controlId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from controls where id = ? and deleted_at is null",
                Integer.class, controlId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Control not found");
        }
    }
}
