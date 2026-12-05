package com.cogniforge.policy;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PolicyApiTest {

    private static final String PREFIX = "Policy test ";
    private static final String OFFICER = "officer@example.com";
    private static final String MANAGER = "manager@example.com";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        cleanUp();
        jdbc.update("insert into users (email, full_name, role_id, status) " +
                "select '" + OFFICER + "', 'Officer', id, 'ACTIVE' from roles " +
                "where name = 'SECURITY_OFFICER' on conflict (email) do nothing");
        jdbc.update("insert into users (email, full_name, role_id, status) " +
                "select '" + MANAGER + "', 'Manager', id, 'ACTIVE' from roles " +
                "where name = 'SECURITY_MANAGER' on conflict (email) do nothing");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from policy_versions where policy_id in " +
                "(select id from policies where title like 'Policy test %')");
        jdbc.update("delete from policies where title like 'Policy test %'");
        jdbc.update("delete from controls where code like 'POLTEST-%'");
    }

    private static String policyBody(String title, String effective, String expiry) {
        return "{\"title\":\"" + title + "\",\"category\":\"Access\",\"effectiveDate\":\"" + effective +
                "\",\"expiryDate\":\"" + expiry + "\"}";
    }

    private long createPolicy(String suffix) throws Exception {
        String json = mvc.perform(post("/api/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyBody(PREFIX + suffix, "2026-01-01", "2027-01-01")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("id").asLong();
    }

    private long latestVersion(long policyId) {
        Long v = jdbc.queryForObject(
                "select id from policy_versions where policy_id = ? order by id desc limit 1", Long.class, policyId);
        return v == null ? 0 : v;
    }

    private String versionStatus(long versionId) {
        return jdbc.queryForObject("select status from policy_versions where id = ?", String.class, versionId);
    }

    @Test
    void anonymousListIsRefused() throws Exception {
        mvc.perform(get("/api/policies")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_ASSESSOR")
    void wrongRoleCannotCreate() throws Exception {
        mvc.perform(post("/api/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyBody(PREFIX + "X", "2026-01-01", "2027-01-01")))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void officerCreatesPolicyWithFirstDraftVersion() throws Exception {
        long id = createPolicy("A");
        mvc.perform(get("/api/policies/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versions.length()").value(1))
                .andExpect(jsonPath("$.versions[0].version").value("1.0"))
                .andExpect(jsonPath("$.versions[0].status").value("DRAFT"));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void expiryBeforeEffectiveIsRefused() throws Exception {
        mvc.perform(post("/api/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyBody(PREFIX + "Dates", "2027-01-01", "2026-01-01")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void duplicateTitleIsRefused() throws Exception {
        createPolicy("Dup");
        mvc.perform(post("/api/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyBody(PREFIX + "Dup", "2026-01-01", "2027-01-01")))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void approvalWorkflowEndsWithPublishedVersion() throws Exception {
        long policyId = createPolicy("Flow");
        long versionId = latestVersion(policyId);

        mvc.perform(post("/api/policies/versions/" + versionId + "/submit")).andExpect(status().isOk());
        mvc.perform(get("/api/policies/approvals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].versionId", hasItem((int) versionId)));

        mvc.perform(post("/api/policies/versions/" + versionId + "/review")
                        .with(user(MANAGER).roles("SECURITY_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk());
        assertThat(versionStatus(versionId)).isEqualTo("APPROVED");

        mvc.perform(post("/api/policies/versions/" + versionId + "/publish")
                        .with(user(MANAGER).roles("SECURITY_MANAGER")))
                .andExpect(status().isOk());
        assertThat(versionStatus(versionId)).isEqualTo("PUBLISHED");
    }

    @Test
    @WithMockUser(username = MANAGER, roles = "SECURITY_MANAGER")
    void authorCannotReviewOwnVersion() throws Exception {
        long policyId = createPolicy("Own");
        long versionId = latestVersion(policyId);
        mvc.perform(post("/api/policies/versions/" + versionId + "/submit")).andExpect(status().isOk());
        mvc.perform(post("/api/policies/versions/" + versionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void requestingChangesNeedsACommentAndReturnsToAuthor() throws Exception {
        long policyId = createPolicy("Changes");
        long versionId = latestVersion(policyId);
        mvc.perform(post("/api/policies/versions/" + versionId + "/submit")).andExpect(status().isOk());

        mvc.perform(post("/api/policies/versions/" + versionId + "/review")
                        .with(user(MANAGER).roles("SECURITY_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REQUEST_CHANGES\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/policies/versions/" + versionId + "/review")
                        .with(user(MANAGER).roles("SECURITY_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REQUEST_CHANGES\",\"comment\":\"Add scope\"}"))
                .andExpect(status().isOk());
        assertThat(versionStatus(versionId)).isEqualTo("CHANGES_REQUESTED");
    }

    @Test
    @WithMockUser(username = MANAGER, roles = "SECURITY_MANAGER")
    void draftCannotBePublished() throws Exception {
        long policyId = createPolicy("Draft");
        long versionId = latestVersion(policyId);
        mvc.perform(post("/api/policies/versions/" + versionId + "/publish"))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void controlsCanBeLinkedAndUnknownControlIsRefused() throws Exception {
        long policyId = createPolicy("Links");
        Long controlId = jdbc.queryForObject(
                "insert into controls (code, name, category) values ('POLTEST-1', 'Policy test control', 'TECHNOLOGICAL') " +
                "returning id", Long.class);

        mvc.perform(put("/api/policies/" + policyId + "/controls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"controlIds\":[" + controlId + "]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/policies/" + policyId))
                .andExpect(jsonPath("$.controls[0]").value("POLTEST-1"));

        mvc.perform(put("/api/policies/" + policyId + "/controls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"controlIds\":[999999999]}"))
                .andExpect(status().isBadRequest());
    }
    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void createAcceptsVersionChangeNoteFileNameAndOwner() throws Exception {
        Long managerId = jdbc.queryForObject("select id from users where email = ?", Long.class, MANAGER);
        String body = "{\"title\":\"" + PREFIX + "Upload\",\"category\":\"Operations\"," +
                "\"effectiveDate\":\"2026-01-01\",\"expiryDate\":\"2027-01-01\",\"version\":\"2.0\"," +
                "\"changeNote\":\"Updated escalation matrix\",\"fileName\":\"plan.pdf\",\"ownerId\":" + managerId + "}";
        String json = mvc.perform(post("/api/policies").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(json).get("id").asLong();

        mvc.perform(get("/api/policies/" + id))
                .andExpect(jsonPath("$.owner").value("Manager"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.versions[0].version").value("2.0"))
                .andExpect(jsonPath("$.versions[0].changeNote").value("Updated escalation matrix"))
                .andExpect(jsonPath("$.versions[0].fileName").value("plan.pdf"));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void createWithUnknownOwnerIsRefused() throws Exception {
        String body = "{\"title\":\"" + PREFIX + "Owner\",\"category\":\"Access\"," +
                "\"effectiveDate\":\"2026-01-01\",\"expiryDate\":\"2027-01-01\",\"ownerId\":999999999}";
        mvc.perform(post("/api/policies").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void newVersionStoresFileName() throws Exception {
        long policyId = createPolicy("NewVer");
        long first = latestVersion(policyId);
        jdbc.update("update policy_versions set status = 'PUBLISHED' where id = ?", first);
        mvc.perform(post("/api/policies/" + policyId + "/versions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":\"1.1\",\"changeNote\":\"Annual review\"," +
                                "\"effectiveDate\":\"2026-02-01\",\"expiryDate\":\"2027-02-01\",\"fileName\":\"v11.docx\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/policies/" + policyId))
                .andExpect(jsonPath("$.versions[0].version").value("1.1"))
                .andExpect(jsonPath("$.versions[0].fileName").value("v11.docx"));
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void approvalViewsListApprovedByMeAndRejected() throws Exception {
        long approvedPolicy = createPolicy("ViewA");
        long approvedVersion = latestVersion(approvedPolicy);
        long rejectedPolicy = createPolicy("ViewR");
        long rejectedVersion = latestVersion(rejectedPolicy);
        mvc.perform(post("/api/policies/versions/" + approvedVersion + "/submit")).andExpect(status().isOk());
        mvc.perform(post("/api/policies/versions/" + rejectedVersion + "/submit")).andExpect(status().isOk());

        mvc.perform(get("/api/policies/approvals"))
                .andExpect(jsonPath("$[?(@.versionId == " + approvedVersion + ")].changeNote").value("Initial draft"))
                .andExpect(jsonPath("$[?(@.versionId == " + approvedVersion + ")].policyId").value((int) approvedPolicy));

        mvc.perform(post("/api/policies/versions/" + approvedVersion + "/review")
                        .with(user(MANAGER).roles("SECURITY_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/policies/versions/" + rejectedVersion + "/review")
                        .with(user(MANAGER).roles("SECURITY_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REQUEST_CHANGES\",\"comment\":\"Add scope\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/policies/approvals?view=approved").with(user(MANAGER).roles("SECURITY_MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].versionId", hasItem((int) approvedVersion)))
                .andExpect(jsonPath("$[*].versionId", not(hasItem((int) rejectedVersion))));
        mvc.perform(get("/api/policies/approvals?view=rejected"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.versionId == " + rejectedVersion + ")].reviewComment").value("Add scope"))
                .andExpect(jsonPath("$[?(@.versionId == " + rejectedVersion + ")].reviewer").value("Manager"));
        mvc.perform(get("/api/policies/" + approvedPolicy))
                .andExpect(jsonPath("$.versions[0].reviewer").value("Manager"))
                .andExpect(jsonPath("$.versions[0].reviewedAt").isNotEmpty());
    }

    @Test
    @WithMockUser(username = OFFICER, roles = "SECURITY_OFFICER")
    void unknownApprovalViewIsRefused() throws Exception {
        mvc.perform(get("/api/policies/approvals?view=everything")).andExpect(status().isBadRequest());
    }
}
