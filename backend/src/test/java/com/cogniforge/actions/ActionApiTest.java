package com.cogniforge.actions;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ActionApiTest {

    private static final String TITLE = "Action test";
    private static final String OFFICER = "officer@example.com";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from corrective_actions where gap_id in (" +
                "select g.id from compliance_gaps g " +
                "join checklist_items ci on ci.id = g.checklist_item_id " +
                "join assessments a on a.id = ci.assessment_id where a.title = ?)", TITLE);
        jdbc.update("delete from compliance_gaps where checklist_item_id in (" +
                "select ci.id from checklist_items ci " +
                "join assessments a on a.id = ci.assessment_id where a.title = ?)", TITLE);
        jdbc.update("delete from assessments where title = ?", TITLE);
    }

    private long createOpenGap() {
        jdbc.update("insert into users (email, full_name, role_id, status) " +
                "select '" + OFFICER + "', 'Officer', id, 'ACTIVE' from roles " +
                "where name = 'SECURITY_OFFICER' on conflict (email) do nothing");
        Long userId = jdbc.queryForObject("select id from users where email = ?", Long.class, OFFICER);
        Long assessmentId = jdbc.queryForObject(
                "insert into assessments (title, framework_id, created_by) " +
                "select ?, id, ? from frameworks where code = 'ISO27001' returning id",
                Long.class, TITLE, userId);
        Long itemId = jdbc.queryForObject(
                "insert into checklist_items (assessment_id, requirement_id, result) " +
                "select ?, r.id, 'FAIL' from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = 'ISO27001' order by r.id limit 1 returning id",
                Long.class, assessmentId);
        Long gapId = jdbc.queryForObject(
                "insert into compliance_gaps (checklist_item_id, description) values (?, 'Test gap') returning id",
                Long.class, itemId);
        return gapId;
    }

    private static String body(long gapId, String dueDate) {
        return "{\"gapId\":" + gapId + ",\"title\":\"Fix it\",\"dueDate\":\"" + dueDate + "\"}";
    }

    private static String future() {
        return LocalDate.now().plusDays(14).toString();
    }

    private long createAction(long gapId) throws Exception {
        String json = mvc.perform(post("/api/actions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(gapId, future())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(json).get("id").asLong();
    }

    private void setStatus(long actionId, String value, int expected) throws Exception {
        mvc.perform(put("/api/actions/" + actionId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + value + "\"}"))
                .andExpect(status().is(expected));
    }

    @Test
    void anonymousCreateIsRefused() throws Exception {
        mvc.perform(post("/api/actions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(1, future())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_ASSESSOR")
    void wrongRoleCannotCreate() throws Exception {
        mvc.perform(post("/api/actions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(1, future())))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void unknownGapIsNotFound() throws Exception {
        createOpenGap(); // makes sure the officer user exists
        mvc.perform(post("/api/actions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(999999999L, future())))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void pastDueDateIsRefused() throws Exception {
        long gapId = createOpenGap();
        mvc.perform(post("/api/actions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(gapId, "2020-01-01")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void officerCreatesActionAndListsIt() throws Exception {
        long gapId = createOpenGap();
        createAction(gapId);
        mvc.perform(get("/api/actions").param("gapId", String.valueOf(gapId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("OPEN"));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void completingTheLastActionResolvesTheGap() throws Exception {
        long gapId = createOpenGap();
        long actionId = createAction(gapId);
        setStatus(actionId, "IN_PROGRESS", 200);
        String before = jdbc.queryForObject("select status from compliance_gaps where id = ?", String.class, gapId);
        assertThat(before).isEqualTo("OPEN");
        setStatus(actionId, "DONE", 200);
        String after = jdbc.queryForObject("select status from compliance_gaps where id = ?", String.class, gapId);
        assertThat(after).isEqualTo("RESOLVED");
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void doneActionCannotGoBack() throws Exception {
        long gapId = createOpenGap();
        long actionId = createAction(gapId);
        setStatus(actionId, "DONE", 200);
        setStatus(actionId, "IN_PROGRESS", 409);
    }

    @Test
    void anonymousListIsRefused() throws Exception {
        mvc.perform(get("/api/actions")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void listAllIncludesJoinedDetails() throws Exception {
        long gapId = createOpenGap();
        long actionId = createAction(gapId);
        String row = "$[?(@.id == " + actionId + ")]";
        mvc.perform(get("/api/actions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(row + ".title", contains("Fix it")))
                .andExpect(jsonPath(row + ".gapDescription", contains("Test gap")))
                .andExpect(jsonPath(row + ".createdByName", contains("Officer")))
                .andExpect(jsonPath(row + ".overdue", contains(false)));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void mineOnlyListsActionsAssignedToMe() throws Exception {
        long gapId = createOpenGap();
        long mineId = createAction(gapId);
        long otherId = createAction(gapId);
        jdbc.update("update corrective_actions set assignee_id = (select id from users where email = ?) where id = ?",
                OFFICER, mineId);
        mvc.perform(get("/api/actions").param("mine", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + mineId + ")].assigneeName", contains("Officer")))
                .andExpect(jsonPath("$[?(@.id == " + otherId + ")]", empty()));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void detailShowsActionAndOverdueFlag() throws Exception {
        long gapId = createOpenGap();
        long actionId = createAction(gapId);
        jdbc.update("update corrective_actions set due_date = current_date - 3 where id = ?", actionId);
        mvc.perform(get("/api/actions/" + actionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(actionId))
                .andExpect(jsonPath("$.gapId").value(gapId))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.clauseRef").isNotEmpty())
                .andExpect(jsonPath("$.overdue").value(true));
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void unknownActionIsNotFound() throws Exception {
        mvc.perform(get("/api/actions/999999999")).andExpect(status().isNotFound());
    }
}
