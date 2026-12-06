package com.cogniforge.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTest {

    private static final String CODE = "RPT-T1";
    private static final String TITLE = "Report test";
    private static final String OWNER = "report-test@example.com";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from corrective_actions where title = ?", TITLE);
        jdbc.update("delete from compliance_gaps where checklist_item_id in (" +
                "select ci.id from checklist_items ci join assessments a on a.id = ci.assessment_id where a.title = ?)", TITLE);
        jdbc.update("delete from assessments where title = ?", TITLE);
        jdbc.update("delete from evidence where title = ?", TITLE);
        jdbc.update("delete from control_requirement where control_id in (select id from controls where code = ?)", CODE);
        jdbc.update("delete from controls where code = ?", CODE);
        jdbc.update("delete from policy_versions where policy_id in (select id from policies where title = ?)", TITLE);
        jdbc.update("delete from policies where title = ?", TITLE);
        jdbc.update("delete from users where email = ?", OWNER);
    }

    @Test
    void anonymousRequestIsRefused() throws Exception {
        mvc.perform(get("/api/reports/readiness").param("framework", "ISO27001")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SECURITY_MANAGER", "SECURITY_OFFICER", "IT_ADMINISTRATOR",
            "COMPLIANCE_OFFICER", "INTERNAL_ASSESSOR", "EXECUTIVE_REVIEWER"})
    void everyRoleCanReadEveryReport(String role) throws Exception {
        for (String type : new String[] {"readiness", "controls", "evidence", "gaps", "policies"}) {
            mvc.perform(get("/api/reports/" + type).param("framework", "ISO27001").with(user("u").roles(role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value(type.toUpperCase()))
                    .andExpect(jsonPath("$.metrics").isArray())
                    .andExpect(jsonPath("$.chart").isArray())
                    .andExpect(jsonPath("$.head").isArray());
        }
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void periodDefaultsToLast30Days() throws Exception {
        LocalDate today = LocalDate.now();
        mvc.perform(get("/api/reports/controls").param("framework", "ISO27001"))
                .andExpect(jsonPath("$.to").value(today.toString()))
                .andExpect(jsonPath("$.from").value(today.minusDays(30).toString()));
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void badInputIsRejected() throws Exception {
        mvc.perform(get("/api/reports/nope").param("framework", "ISO27001")).andExpect(status().isNotFound());
        mvc.perform(get("/api/reports/readiness").param("framework", "NOPE")).andExpect(status().isNotFound());
        mvc.perform(get("/api/reports/controls").param("framework", "NOPE")).andExpect(status().isNotFound());
        mvc.perform(get("/api/reports/controls").param("framework", "ISO27001")
                .param("from", "2026-02-01").param("to", "2026-01-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/controls").param("framework", "ISO27001")
                .param("from", "not-a-date")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/controls")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void countsReflectNewRecords() throws Exception {
        JsonNode controls0 = report("controls");
        JsonNode evidence0 = report("evidence");
        JsonNode gaps0 = report("gaps");
        JsonNode policies0 = report("policies");
        JsonNode readiness0 = report("readiness");

        seed();

        JsonNode controls = report("controls");
        assertThat(delta(controls, controls0, "EFFECTIVE")).isEqualTo(1);
        assertThat(delta(controls, controls0, "total")).isEqualTo(1);
        assertThat(delta(controls, controls0, "added")).isEqualTo(1);

        JsonNode evidence = report("evidence");
        assertThat(delta(evidence, evidence0, "APPROVED")).isEqualTo(1);
        assertThat(delta(evidence, evidence0, "EXPIRING")).isEqualTo(1);
        assertThat(delta(evidence, evidence0, "total")).isEqualTo(2);
        assertThat(delta(evidence, evidence0, "collected")).isEqualTo(2);

        JsonNode gaps = report("gaps");
        assertThat(delta(gaps, gaps0, "open")).isEqualTo(1);
        assertThat(delta(gaps, gaps0, "openActions")).isEqualTo(1);
        assertThat(delta(gaps, gaps0, "overdue")).isEqualTo(1);
        assertThat(delta(gaps, gaps0, "noAction")).isZero();
        assertThat(delta(gaps, gaps0, "gapsRaised")).isEqualTo(1);

        JsonNode policies = report("policies");
        assertThat(delta(policies, policies0, "DRAFT")).isEqualTo(1);
        assertThat(delta(policies, policies0, "added")).isEqualTo(1);

        JsonNode readiness = report("readiness");
        assertThat(delta(readiness, readiness0, "gaps")).isEqualTo(1);
        assertThat(delta(readiness, readiness0, "actions")).isEqualTo(1);
        assertThat(readiness.get("score").isNumber()).isTrue();
        assertThat(readiness.get("chart").size()).isGreaterThan(0);
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void periodExcludesActivityOutsideIt() throws Exception {
        seed();
        JsonNode old = json.readTree(mvc.perform(get("/api/reports/controls").param("framework", "ISO27001")
                .param("from", "2000-01-01").param("to", "2000-01-31")).andReturn().getResponse().getContentAsString());
        assertThat(metric(old, "added")).isZero();
    }

    private void seed() {
        jdbc.update("insert into users (email, full_name, role_id, status) select ?, 'Report Tester', id, 'ACTIVE' " +
                "from roles where name = 'SECURITY_OFFICER'", OWNER);
        long userId = jdbc.queryForObject("select id from users where email = ?", Long.class, OWNER);
        long reqId = jdbc.queryForObject("select r.id from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = 'ISO27001' order by r.id limit 1", Long.class);
        long controlId = jdbc.queryForObject("insert into controls (code, name, category, status) " +
                "values (?, 'Report test control', 'TECHNOLOGICAL', 'EFFECTIVE') returning id", Long.class, CODE);
        jdbc.update("insert into control_requirement (control_id, requirement_id) values (?, ?)", controlId, reqId);
        jdbc.update("insert into evidence (control_id, title, evidence_type, collected_on, valid_until, review_status, submitted_by) " +
                "values (?, ?, 'REPORT', current_date, current_date + 200, 'APPROVED', ?), " +
                "(?, ?, 'LOG', current_date, current_date + 5, 'APPROVED', ?)",
                controlId, TITLE, userId, controlId, TITLE, userId);
        long assessmentId = jdbc.queryForObject("insert into assessments (title, framework_id, created_by) " +
                "select ?, id, ? from frameworks where code = 'ISO27001' returning id", Long.class, TITLE, userId);
        long itemId = jdbc.queryForObject("insert into checklist_items (assessment_id, requirement_id, result) " +
                "values (?, ?, 'FAIL') returning id", Long.class, assessmentId, reqId);
        long gapId = jdbc.queryForObject("insert into compliance_gaps (checklist_item_id, description) " +
                "values (?, 'Report test gap') returning id", Long.class, itemId);
        jdbc.update("insert into corrective_actions (gap_id, title, due_date, created_by) values (?, ?, current_date - 2, ?)",
                gapId, TITLE, userId);
        long policyId = jdbc.queryForObject("insert into policies (title, category, owner_id) values (?, 'Test', ?) returning id",
                Long.class, TITLE, userId);
        jdbc.update("insert into policy_versions (policy_id, version_label, change_note, author_id, effective_date, expiry_date) " +
                "values (?, '1.0', 'First', ?, current_date, current_date + 365)", policyId, userId);
    }

    private JsonNode report(String type) throws Exception {
        String body = mvc.perform(get("/api/reports/" + type).param("framework", "ISO27001"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static long metric(JsonNode report, String key) {
        for (JsonNode m : report.get("metrics")) {
            if (key.equals(m.get("key").asText())) return m.get("value").asLong();
        }
        throw new AssertionError("No metric " + key);
    }

    private static long delta(JsonNode after, JsonNode before, String key) {
        return metric(after, key) - metric(before, key);
    }
}
