package com.cogniforge.compliance;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RequirementApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void anonymousCannotReadRequirements() throws Exception {
        mvc.perform(get("/api/requirements?framework=ISO27001")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/requirements/1")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void listsEveryRequirementOfTheFrameworkWithAStatus() throws Exception {
        int expected = jdbc.queryForObject(
                "select count(*) from requirements r join frameworks f on f.id = r.framework_id where f.code = 'ISO27001'",
                Integer.class);
        String json = mvc.perform(get("/api/requirements?framework=ISO27001"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> statuses = JsonPath.read(json, "$[*].status");
        assertThat(statuses).hasSize(expected)
                .allMatch(s -> List.of("COVERED", "PARTIAL", "GAP", "NOT_ASSESSED").contains(s));
        assertThat((String) JsonPath.read(json, "$[0].clauseRef")).isEqualTo("A.5.1");
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void unknownRequirementIsNotFound() throws Exception {
        mvc.perform(get("/api/requirements/999999999")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "req-tester@example.com", roles = "INTERNAL_ASSESSOR")
    void detailShowsControlsFindingsAndGapsAsResultsChange() throws Exception {
        jdbc.update("insert into users (email, full_name, role_id, status) " +
                "select 'req-tester@example.com', 'Req Tester', id, 'ACTIVE' from roles where name = 'INTERNAL_ASSESSOR' " +
                "on conflict (email) do nothing");

        // An isolated framework with one requirement, so other tests cannot change its status.
        // Clause refs must stay unique across all frameworks (FrameworkSeedTest), hence the suffix.
        String suffix = String.valueOf(System.nanoTime() % 1_000_000_000L);
        long frameworkId = jdbc.queryForObject(
                "insert into frameworks (code, name, version) values (?, 'Test framework', '1') returning id",
                Long.class, "T" + suffix);
        String controlCode = "C" + suffix;
        try {
            long requirementId = jdbc.queryForObject(
                    "insert into requirements (framework_id, clause_ref, title) values (?, ?, 'Test requirement') returning id",
                    Long.class, frameworkId, "A.1." + suffix);
            long controlId = jdbc.queryForObject(
                    "insert into controls (code, name, category, status) values (?, 'Test control', 'TECHNOLOGICAL', 'EFFECTIVE') returning id",
                    Long.class, controlCode);
            jdbc.update("insert into control_requirement (control_id, requirement_id) values (?, ?)", controlId, requirementId);

            String created = mvc.perform(post("/api/assessments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Req test\",\"frameworkId\":" + frameworkId + "}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            long assessmentId = ((Number) JsonPath.read(created, "$.id")).longValue();
            long itemId = jdbc.queryForObject(
                    "select id from checklist_items where assessment_id = ?", Long.class, assessmentId);

            String before = detail(requirementId);
            assertThat((String) JsonPath.read(before, "$.status")).isEqualTo("NOT_ASSESSED");
            assertThat((Integer) JsonPath.read(before, "$.coverage")).isEqualTo(100);
            assertThat((String) JsonPath.read(before, "$.controls[0].code")).isEqualTo(controlCode);

            record(assessmentId, itemId, "FAIL");
            String failed = detail(requirementId);
            assertThat((String) JsonPath.read(failed, "$.status")).isEqualTo("GAP");
            assertThat((String) JsonPath.read(failed, "$.findings[0].result")).isEqualTo("FAIL");
            assertThat((String) JsonPath.read(failed, "$.findings[0].assessedByName")).isEqualTo("Req Tester");
            assertThat((List<?>) JsonPath.read(failed, "$.openGaps")).hasSize(1);

            record(assessmentId, itemId, "PASS");
            String passed = detail(requirementId);
            assertThat((String) JsonPath.read(passed, "$.status")).isEqualTo("COVERED");
            assertThat((List<?>) JsonPath.read(passed, "$.openGaps")).isEmpty();

            String list = mvc.perform(get("/api/requirements?framework=T" + suffix))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat((Integer) JsonPath.read(list, "$[0].controlCount")).isEqualTo(1);
            assertThat((String) JsonPath.read(list, "$[0].status")).isEqualTo("COVERED");
        } finally {
            removeTestData(frameworkId, controlCode);
        }
    }

    @Test
    void statusRules() {
        assertThat(RequirementService.status(true, "PASS", 1, 1)).isEqualTo("GAP");
        assertThat(RequirementService.status(false, "FAIL", 1, 1)).isEqualTo("GAP");
        assertThat(RequirementService.status(false, "PASS", 2, 2)).isEqualTo("COVERED");
        assertThat(RequirementService.status(false, "PASS", 2, 1)).isEqualTo("PARTIAL");
        assertThat(RequirementService.status(false, "PASS", 0, 0)).isEqualTo("PARTIAL");
        assertThat(RequirementService.status(false, null, 1, 1)).isEqualTo("NOT_ASSESSED");
    }

    // Deletes everything the detail test created, children first, so no test framework is left behind.
    private void removeTestData(long frameworkId, String controlCode) {
        jdbc.update("delete from compliance_gaps where checklist_item_id in (select ci.id from checklist_items ci " +
                "join assessments a on a.id = ci.assessment_id where a.framework_id = ?)", frameworkId);
        jdbc.update("delete from assessments where framework_id = ?", frameworkId);
        jdbc.update("delete from controls where code = ?", controlCode);
        jdbc.update("delete from requirements where framework_id = ?", frameworkId);
        jdbc.update("delete from frameworks where id = ?", frameworkId);
        jdbc.update("delete from users where email = 'req-tester@example.com'");
    }

    private String detail(long requirementId) throws Exception {
        return mvc.perform(get("/api/requirements/" + requirementId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void record(long assessmentId, long itemId, String result) throws Exception {
        mvc.perform(put("/api/assessments/" + assessmentId + "/checklist/" + itemId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"" + result + "\"}"))
                .andExpect(status().isOk());
    }
}
