package com.cogniforge.auth;

import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An access token stops working the moment its session is revoked, whatever revoked it. */
@SpringBootTest
@AutoConfigureMockMvc
class SessionRevocationApiTest {

    private static final String PREFIX = "revoke-test-";
    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    JwtService jwtService;

    @Autowired
    UserRepository users;

    private record Browser(String access, String refresh) {}

    // Deleting the users removes their refresh tokens too (ON DELETE CASCADE).
    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }

    private String insertActiveUser() {
        String email = PREFIX + UUID.randomUUID() + "@example.com";
        jdbc.update("insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Revoke Tester', id, 'ACTIVE', ? from roles where name = 'SECURITY_OFFICER'",
                email, encoder.encode(PASSWORD));
        return email;
    }

    private Browser login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("10.254." + (int) (Math.random() * 250) + ".1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String refresh = cookie.substring(RefreshCookie.NAME.length() + 1, cookie.indexOf(';'));
        return new Browser(JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken"), refresh);
    }

    private ResultActions me(String access) throws Exception {
        return mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access));
    }

    private Cookie cookie(Browser browser) {
        return new Cookie(RefreshCookie.NAME, browser.refresh());
    }

    @Test
    void accessTokensCarryTheSessionId() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email);
        Claims claims = jwtService.parse(browser.access());
        String family = jdbc.queryForObject("select t.family_id::text from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ?", String.class, email);
        assertThat(claims.get(JwtService.SESSION_CLAIM, String.class)).isEqualTo(family);

        // A refreshed token keeps the same session id.
        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(cookie(browser))).andExpect(status().isOk()).andReturn();
        String access = JsonPath.read(refreshed.getResponse().getContentAsString(), "$.accessToken");
        assertThat(jwtService.parse(access).get(JwtService.SESSION_CLAIM, String.class)).isEqualTo(family);
        me(access).andExpect(status().isOk());
        // The rotated-out access token of the same session still works: the session is live.
        me(browser.access()).andExpect(status().isOk());
    }

    @Test
    void signOutRejectsTheAccessTokenAtOnce() throws Exception {
        Browser browser = login(insertActiveUser());
        me(browser.access()).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").cookie(cookie(browser))).andExpect(status().isNoContent());
        me(browser.access()).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/controls").header(HttpHeaders.AUTHORIZATION, "Bearer " + browser.access()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void signOutEverywhereRejectsEveryAccessTokenIncludingThisOne() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email);
        Browser phone = login(email);
        mvc.perform(post("/api/auth/logout-all").header(HttpHeaders.AUTHORIZATION, "Bearer " + laptop.access())
                .cookie(cookie(laptop))).andExpect(status().isNoContent());
        me(laptop.access()).andExpect(status().isUnauthorized());
        me(phone.access()).andExpect(status().isUnauthorized());
    }

    @Test
    void revokingOneSessionRejectsOnlyThatSessionsToken() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email);
        Browser phone = login(email);
        String phoneSession = jwtService.parse(phone.access()).get(JwtService.SESSION_CLAIM, String.class);

        mvc.perform(delete("/api/auth/sessions/" + phoneSession)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + laptop.access()).cookie(cookie(laptop)))
                .andExpect(status().isNoContent());
        me(phone.access()).andExpect(status().isUnauthorized());
        me(laptop.access()).andExpect(status().isOk());
    }

    @Test
    void passwordChangeRejectsTheOtherSessionsTokensButKeepsThisOne() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email);
        Browser phone = login(email);
        mvc.perform(put("/api/auth/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + laptop.access()).cookie(cookie(laptop))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"another-long-passphrase\"}"))
                .andExpect(status().isNoContent());
        me(phone.access()).andExpect(status().isUnauthorized());
        me(laptop.access()).andExpect(status().isOk());
    }

    @Test
    void deactivationRejectsTheUsersTokensAtOnce() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email);
        long id = jdbc.queryForObject("select id from users where email = ?", Long.class, email);
        mvc.perform(post("/api/admin/users/" + id + "/deactivate")
                        .with(user(PREFIX + "admin@example.com").roles("IT_ADMINISTRATOR")))
                .andExpect(status().isOk());
        me(browser.access()).andExpect(status().isUnauthorized());

        // Even if the user were switched back on, the revoked session stays dead.
        jdbc.update("update users set status = 'ACTIVE' where id = ?", id);
        me(browser.access()).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenReuseRejectsTheSessionsAccessTokens() throws Exception {
        Browser browser = login(insertActiveUser());
        mvc.perform(post("/api/auth/refresh").cookie(cookie(browser))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(cookie(browser))).andExpect(status().isUnauthorized());
        me(browser.access()).andExpect(status().isUnauthorized());
    }

    @Test
    void anExpiredSessionRejectsItsAccessTokens() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email);
        jdbc.update("update refresh_tokens set expires_at = now() - interval '1 second' " +
                "where user_id = (select id from users where email = ?)", email);
        me(browser.access()).andExpect(status().isUnauthorized());
    }

    @Test
    void tokensWithoutASessionIdWorkUntilTheyExpireButUnknownSessionsDoNot() throws Exception {
        String email = insertActiveUser();
        User user = users.findByEmailIgnoreCase(email).orElseThrow();
        me(jwtService.issue(user)).andExpect(status().isOk());
        me(jwtService.issue(user, UUID.randomUUID())).andExpect(status().isUnauthorized());

        // A real session of another user cannot be borrowed.
        Browser other = login(insertActiveUser());
        UUID otherSession = UUID.fromString(jwtService.parse(other.access()).get(JwtService.SESSION_CLAIM, String.class));
        me(jwtService.issue(user, otherSession)).andExpect(status().isUnauthorized());
    }
}
