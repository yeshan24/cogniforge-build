package com.cogniforge.auth;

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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminUserApiTest {

    private static final String PREFIX = "useradmin-test-";
    private static final String ADMIN = PREFIX + "admin@example.com";
    private static final String MEMBER = PREFIX + "member@example.com";
    private static final String INVITEE = PREFIX + "invitee@example.com";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtService jwtService;

    @Autowired
    UserRepository users;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }

    private long insertUser(String email, String status, String passwordHash) {
        return jdbc.queryForObject(
                "insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Test User', id, ?, ? from roles where name = 'SECURITY_OFFICER' returning id",
                Long.class, email, status, passwordHash);
    }

    private long invite() throws Exception {
        mvc.perform(post("/api/admin/users").with(user(ADMIN).roles("IT_ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + INVITEE + "\",\"fullName\":\"Invitee\",\"role\":\"INTERNAL_ASSESSOR\"}"))
                .andExpect(status().isCreated());
        return jdbc.queryForObject("select id from users where email = ?", Long.class, INVITEE);
    }

    @Test
    void otherRolesAreRefused() throws Exception {
        long id = insertUser(MEMBER, "ACTIVE", "x");
        for (String role : new String[] {"SECURITY_MANAGER", "SECURITY_OFFICER", "COMPLIANCE_OFFICER",
                "INTERNAL_ASSESSOR", "EXECUTIVE_REVIEWER"}) {
            mvc.perform(get("/api/admin/users").with(user(ADMIN).roles(role))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/users/" + id + "/deactivate").with(user(ADMIN).roles(role)))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/users/" + id + "/activate").with(user(ADMIN).roles(role)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select status from users where id = ?", String.class, id)).isEqualTo("ACTIVE");
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "IT_ADMINISTRATOR")
    void listShowsUsersWithoutSecrets() throws Exception {
        invite();
        String body = mvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains(INVITEE, "\"status\":\"INVITED\"", "\"role\":\"INTERNAL_ASSESSOR\"");
        assertThat(body).doesNotContain("invitationToken", "passwordHash", "Hash");
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "IT_ADMINISTRATOR")
    void deactivatingAnInviteeCancelsTheInvitation() throws Exception {
        long id = invite();

        mvc.perform(post("/api/admin/users/" + id + "/deactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.canActivate").value(false));
        assertThat(jdbc.queryForObject("select invitation_token_hash from users where id = ?", String.class, id)).isNull();

        // Never set a password, so it cannot simply be switched back on.
        mvc.perform(post("/api/admin/users/" + id + "/activate")).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "IT_ADMINISTRATOR")
    void deactivateAndReactivate() throws Exception {
        long id = insertUser(MEMBER, "ACTIVE", "x");

        mvc.perform(post("/api/admin/users/" + id + "/deactivate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.canActivate").value(true));
        mvc.perform(post("/api/admin/users/" + id + "/deactivate")).andExpect(status().isConflict());

        mvc.perform(post("/api/admin/users/" + id + "/activate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(post("/api/admin/users/" + id + "/activate")).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "IT_ADMINISTRATOR")
    void adminCannotDeactivateThemselves() throws Exception {
        long id = insertUser(ADMIN, "ACTIVE", "x");
        mvc.perform(post("/api/admin/users/" + id + "/deactivate")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select status from users where id = ?", String.class, id)).isEqualTo("ACTIVE");
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "IT_ADMINISTRATOR")
    void unknownUserIsNotFound() throws Exception {
        mvc.perform(post("/api/admin/users/999999999/deactivate")).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/users/999999999/activate")).andExpect(status().isNotFound());
    }

    @Test
    void deactivatedUserTokenStopsWorking() throws Exception {
        insertUser(MEMBER, "ACTIVE", "x");
        String token = jwtService.issue(users.findByEmailIgnoreCase(MEMBER).orElseThrow());

        mvc.perform(get("/api/users").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        jdbc.update("update users set status = 'DISABLED' where email = ?", MEMBER);
        mvc.perform(get("/api/users").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }
}
