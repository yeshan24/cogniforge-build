package com.cogniforge.controls;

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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Endpoints added for the Control Library screens: list counts, next code, matrix, links, owners.
@SpringBootTest
@AutoConfigureMockMvc
class ControlLibraryApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private long createControl(String extraJson) throws Exception {
        String json = mvc.perform(post("/api/controls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"LIB-%s","name":"Library control","category":"TECHNOLOGICAL"%s}
                                """.formatted(unique(), extraJson)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private long activeUser(String fullName) {
        return jdbc.queryForObject("""
                insert into users (email, full_name, status, role_id)
                values (?, ?, 'ACTIVE', (select id from roles where name = 'SECURITY_OFFICER'))
                returning id
                """, Long.class, "lib-" + unique().toLowerCase() + "@example.test", fullName);
    }

    private long policy() {
        long owner = activeUser("Policy Owner");
        return jdbc.queryForObject(
                "insert into policies (title, category, owner_id) values (?, 'ACCESS', ?) returning id",
                Long.class, "Library policy " + unique(), owner);
    }

    private List<Long> twoRequirementIds() {
        return jdbc.queryForList(
                "select r.id from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = 'ISO27001' order by r.id limit 2", Long.class);
    }

    @Test
    void anonymousCannotReadNewEndpoints() throws Exception {
        mvc.perform(get("/api/controls/next-code")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/controls/mappings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/controls/1/links")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void createStoresDescriptionFrequencyAndOwnerName() throws Exception {
        long owner = activeUser("Nimali Test");
        long id = createControl("""
                ,"ownerId":%d,"description":"MFA for remote access","testFrequency":"MONTHLY"
                """.formatted(owner).trim());

        mvc.perform(get("/api/controls/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerName").value("Nimali Test"))
                .andExpect(jsonPath("$.description").value("MFA for remote access"))
                .andExpect(jsonPath("$.testFrequency").value("MONTHLY"))
                .andExpect(jsonPath("$.requirementCount").value(0))
                .andExpect(jsonPath("$.evidenceTotal").value(0));
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void controlWithoutOwnerHasNullOwnerAndDefaultFrequency() throws Exception {
        long id = createControl("");
        mvc.perform(get("/api/controls/" + id))
                .andExpect(jsonPath("$.ownerId").doesNotExist())
                .andExpect(jsonPath("$.testFrequency").value("QUARTERLY"));
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void invalidTestFrequencyIsRejected() throws Exception {
        mvc.perform(post("/api/controls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"LIB-%s","name":"X","category":"PEOPLE","testFrequency":"WEEKLY"}
                                """.formatted(unique())))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_ASSESSOR")
    void nextCodeIsAboveHighestCtlCode() throws Exception {
        Integer max = jdbc.queryForObject(
                "select coalesce(max(substring(code from 5)::int), 0) from controls where code ~ '^CTL-[0-9]{3,8}$'",
                Integer.class);
        mvc.perform(get("/api/controls/next-code"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(matchesPattern("^CTL-[0-9]{3,8}$")))
                .andExpect(jsonPath("$.code").value("CTL-%03d".formatted(max + 1)));
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void mappingsListsEveryPairAndListShowsCount() throws Exception {
        long id = createControl("");
        List<Long> req = twoRequirementIds();
        mvc.perform(put("/api/controls/" + id + "/requirements")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirementIds\":[%d,%d]}".formatted(req.get(0), req.get(1))))
                .andExpect(status().isOk());

        String json = mvc.perform(get("/api/controls/mappings"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Integer> mapped = JsonPath.read(json, "$[?(@.controlId == %d)].requirementId".formatted(id));
        assertThat(mapped).hasSize(2);

        mvc.perform(get("/api/controls/" + id)).andExpect(jsonPath("$.requirementCount").value(2));
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void officerLinksPoliciesAndLinksEndpointShowsThem() throws Exception {
        long id = createControl("");
        long policyId = policy();

        mvc.perform(put("/api/controls/" + id + "/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyIds\":[%d]}".formatted(policyId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies[0].id").value(policyId));

        mvc.perform(get("/api/controls/" + id + "/links"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies.length()").value(1))
                .andExpect(jsonPath("$.actions.length()").value(0));

        mvc.perform(put("/api/controls/" + id + "/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyIds\":[]}"))
                .andExpect(jsonPath("$.policies.length()").value(0));
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void unknownPolicyIsBadRequestAndUnknownControlIsNotFound() throws Exception {
        long id = createControl("");
        mvc.perform(put("/api/controls/" + id + "/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyIds\":[999999999]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/controls/999999999/links")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_ASSESSOR")
    void assessorCannotChangePolicyLinks() throws Exception {
        mvc.perform(put("/api/controls/1/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyIds\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void userDirectoryListsActiveUsersWithoutEmail() throws Exception {
        long id = activeUser("Directory Person");
        String json = mvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> names = JsonPath.read(json, "$[?(@.id == %d)].fullName".formatted(id));
        assertThat(names).containsExactly("Directory Person");
        assertThat(json).doesNotContain("@example.test");
    }
}
