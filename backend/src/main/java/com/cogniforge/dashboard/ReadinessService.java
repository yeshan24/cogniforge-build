package com.cogniforge.dashboard;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

// Reads live counts for one framework and applies the readiness formula.
@Service
public class ReadinessService {

    public record Readiness(String framework, int requiredControls, int supportedControls,
                            int openGaps, double score) {}

    private final JdbcTemplate jdbc;

    public ReadinessService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Readiness forFramework(String code) {
        List<Long> ids = jdbc.queryForList("select id from frameworks where code = ?", Long.class, code);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown framework");
        }
        long frameworkId = ids.get(0);

        int required = count(
                "select count(distinct c.id) from controls c " +
                "join control_requirement cr on cr.control_id = c.id " +
                "join requirements r on r.id = cr.requirement_id " +
                "where r.framework_id = ? and c.deleted_at is null", frameworkId);

        int supported = count(
                "select count(distinct c.id) from controls c " +
                "join control_requirement cr on cr.control_id = c.id " +
                "join requirements r on r.id = cr.requirement_id " +
                "join evidence e on e.control_id = c.id " +
                "where r.framework_id = ? and c.deleted_at is null " +
                "and e.review_status = 'APPROVED' and e.valid_until >= current_date", frameworkId);

        int openGaps = count(
                "select count(*) from compliance_gaps g " +
                "join checklist_items ci on ci.id = g.checklist_item_id " +
                "join assessments a on a.id = ci.assessment_id " +
                "where a.framework_id = ? and g.status = 'OPEN'", frameworkId);

        double score = ReadinessCalculator.score(required, supported, openGaps);
        return new Readiness(code, required, supported, openGaps, score);
    }

    private int count(String sql, long frameworkId) {
        Integer n = jdbc.queryForObject(sql, Integer.class, frameworkId);
        return n == null ? 0 : n;
    }
}
