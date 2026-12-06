package com.cogniforge.auth;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AccountApiTest {

    private static final String PREFIX = "account-test-";
    private static final String PASSWORD = "correct-horse-battery";
    private static final String NEW_PASSWORD = "another-long-passphrase";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    /** One signed-in browser: its access token and refresh cookie. */
    private record Browser(String access, String refresh) {
        MockHttpServletRequestBuilder sign(MockHttpServletRequestBuilder request) {
            return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                    .cookie(new Cookie(RefreshCookie.NAME, refresh));
        }
    }

    // Deleting the users removes their refresh tokens too (ON DELETE CASCADE).
    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }

    private String insertActiveUser() {
        String email = PREFIX + UUID.randomUUID() + "@example.com";
        jdbc.update("insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Account Tester', id, 'ACTIVE', ? from roles where name = 'COMPLIANCE_OFFICER'",
                email, encoder.encode(PASSWORD));
        return email;
    }

    private Browser login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("10.252." + (int) (Math.random() * 250) + ".1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("email", email, "password", password)))
                .andExpect(status().isOk())
                .andReturn();
        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String refresh = cookie.substring(RefreshCookie.NAME.length() + 1, cookie.indexOf(';'));
        return new Browser(JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken"), refresh);
    }

    private ResultActions changePassword(Browser browser, String current, String next) throws Exception {
        return mvc.perform(browser.sign(put("/api/auth/password"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("currentPassword", current, "newPassword", next)));
    }

    private ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(new Cookie(RefreshCookie.NAME, token)));
    }

    private static String json(String k1, String v1, String k2, String v2) {
        return "{\"" + k1 + "\":\"" + v1 + "\",\"" + k2 + "\":\"" + v2 + "\"}";
    }

    @Test
    void endpointsNeedAnAccessToken() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/sessions")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/auth/password").contentType(MediaType.APPLICATION_JSON)
                .content(json("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/logout-all")).andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsTheProfileWithoutSecrets() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email, PASSWORD);
        MvcResult result = mvc.perform(browser.sign(get("/api/auth/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.fullName").value("Account Tester"))
                .andExpect(jsonPath("$.role").value("COMPLIANCE_OFFICER"))
                .andExpect(jsonPath("$.memberSince").isNotEmpty())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("password").doesNotContain("$2a$");
    }

    @Test
    void updatingTheProfileChangesOnlyTheName() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email, PASSWORD);
        mvc.perform(browser.sign(put("/api/auth/me")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"  Renamed Tester \",\"email\":\"other@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Renamed Tester"))
                .andExpect(jsonPath("$.email").value(email));
        mvc.perform(browser.sign(put("/api/auth/me")).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void changingThePasswordKeepsThisSessionAndRevokesTheOthers() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email, PASSWORD);
        Browser phone = login(email, PASSWORD);

        changePassword(laptop, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        refresh(laptop.refresh()).andExpect(status().isOk());
        // The new password signs in; the old one no longer does.
        login(email, NEW_PASSWORD);
        mvc.perform(post("/api/auth/login").with(r -> { r.setRemoteAddr("10.253.0.9"); return r; })
                        .contentType(MediaType.APPLICATION_JSON).content(json("email", email, "password", PASSWORD)))
                .andExpect(status().isUnauthorized());
        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(encoder.matches(NEW_PASSWORD, hash)).isTrue();
    }

    @Test
    void passwordChangeRejectsAWrongCurrentPasswordAndWeakOrUnchangedNewOnes() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email, PASSWORD);

        changePassword(browser, "not-my-password", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));
        changePassword(browser, PASSWORD, "too-short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("newPassword")))
                .andExpect(jsonPath("$.message").value(not(containsString("too-short"))));
        changePassword(browser, PASSWORD, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("New password must be different from the current one"));
        changePassword(browser, "", NEW_PASSWORD).andExpect(status().isBadRequest());

        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(encoder.matches(PASSWORD, hash)).isTrue();
        // No session was revoked by the failed attempts.
        refresh(browser.refresh()).andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordsAreRateLimited() throws Exception {
        String email = insertActiveUser();
        Browser browser = login(email, PASSWORD);
        for (int i = 0; i < 5; i++) {
            changePassword(browser, "wrong-password-" + i, NEW_PASSWORD).andExpect(status().isBadRequest());
        }
        // Even the right password is refused until the window passes.
        changePassword(browser, PASSWORD, NEW_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.message").value("Too many password change attempts. Try again later."));
        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(encoder.matches(PASSWORD, hash)).isTrue();
    }

    @Test
    void sessionsListLiveBrowsersAndMarkTheCurrentOne() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email, PASSWORD);
        Browser phone = login(email, PASSWORD);
        Browser old = login(email, PASSWORD);
        mvc.perform(post("/api/auth/logout").cookie(new Cookie(RefreshCookie.NAME, old.refresh())))
                .andExpect(status().isNoContent());

        MvcResult result = mvc.perform(laptop.sign(get("/api/auth/sessions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.current == true)]", hasSize(1)))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        // Neither the raw tokens nor their hashes are returned.
        assertThat(body).doesNotContain(laptop.refresh(), phone.refresh(), AuthService.sha256(laptop.refresh()));

        List<String> others = JsonPath.read(body, "$[?(@.current == false)].id");
        mvc.perform(laptop.sign(delete("/api/auth/sessions/" + others.get(0)))).andExpect(status().isNoContent());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        refresh(laptop.refresh()).andExpect(status().isOk());
    }

    @Test
    void aUserCannotRevokeSomeoneElsesSession() throws Exception {
        Browser mine = login(insertActiveUser(), PASSWORD);
        String otherEmail = insertActiveUser();
        Browser theirs = login(otherEmail, PASSWORD);
        String theirId = jdbc.queryForObject("select t.family_id::text from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ? limit 1", String.class, otherEmail);

        mvc.perform(mine.sign(delete("/api/auth/sessions/" + theirId))).andExpect(status().isNotFound());
        mvc.perform(mine.sign(delete("/api/auth/sessions/not-a-uuid"))).andExpect(status().isNotFound());
        refresh(theirs.refresh()).andExpect(status().isOk());
    }

    @Test
    void logoutAllRevokesEverySessionAndClearsTheCookie() throws Exception {
        String email = insertActiveUser();
        Browser laptop = login(email, PASSWORD);
        Browser phone = login(email, PASSWORD);

        MvcResult result = mvc.perform(laptop.sign(post("/api/auth/logout-all")))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        refresh(laptop.refresh()).andExpect(status().isUnauthorized());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ? and t.revoked_at is null", Integer.class, email)).isZero();
    }
}
