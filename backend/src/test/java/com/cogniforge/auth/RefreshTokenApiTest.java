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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RefreshTokenApiTest {

    private static final String PREFIX = "refresh-test-";
    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    // Deleting the users removes their refresh tokens too (ON DELETE CASCADE).
    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }

    private String insertActiveUser() {
        String email = PREFIX + UUID.randomUUID() + "@example.com";
        jdbc.update("insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Refresh Tester', id, 'ACTIVE', ? from roles where name = 'SECURITY_OFFICER'",
                email, encoder.encode(PASSWORD));
        return email;
    }

    /** Signs in and returns the refresh token from the cookie. */
    private String login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("10.250." + (int) (Math.random() * 250) + ".1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return cookieValue(result);
    }

    private ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(new Cookie(RefreshCookie.NAME, token)));
    }

    private static String setCookie(MvcResult result) {
        String header = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(header).startsWith(RefreshCookie.NAME + "=");
        return header;
    }

    private static String cookieValue(MvcResult result) {
        String header = setCookie(result);
        return header.substring(RefreshCookie.NAME.length() + 1, header.indexOf(';'));
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private int liveTokens(String email) {
        return jdbc.queryForObject("select count(*) from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ? and t.revoked_at is null and t.used_at is null", Integer.class, email);
    }

    @Test
    void loginSetsAHardenedCookieAndStoresOnlyTheHash() throws Exception {
        String email = insertActiveUser();
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("10.251.0.1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String header = setCookie(result);
        assertThat(header).contains("HttpOnly", "SameSite=Strict", "Path=/api/auth", "Max-Age=604800");
        String token = cookieValue(result);
        assertThat(token).hasSizeGreaterThanOrEqualTo(43);

        String stored = jdbc.queryForObject("select t.token_hash from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ?", String.class, email);
        assertThat(stored).isEqualTo(sha256(token)).isNotEqualTo(token);
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens t join users u on u.id = t.user_id " +
                "where u.email = ? and t.expires_at between now() + interval '6 days 23 hours' and now() + interval '7 days 1 minute'",
                Integer.class, email)).isEqualTo(1);
    }

    @Test
    void refreshReturnsANewAccessTokenAndRotatesTheCookie() throws Exception {
        String email = insertActiveUser();
        String first = login(email);

        MvcResult result = refresh(first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.role").value("SECURITY_OFFICER"))
                .andExpect(jsonPath("$.fullName").value("Refresh Tester"))
                .andReturn();
        String second = cookieValue(result);
        assertThat(second).isNotEqualTo(first);
        assertThat(liveTokens(email)).isEqualTo(1);

        // The new token works in turn, and the new access token is accepted by the API.
        String access = JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get("/api/controls")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk());
        refresh(second).andExpect(status().isOk());
    }

    @Test
    void reusingARotatedTokenRevokesTheWholeFamily() throws Exception {
        String email = insertActiveUser();
        String first = login(email);
        String second = cookieValue(refresh(first).andExpect(status().isOk()).andReturn());

        MvcResult reuse = refresh(first).andExpect(status().isUnauthorized()).andReturn();
        assertThat(setCookie(reuse)).contains("Max-Age=0");
        // The thief's or the user's newer token is now dead too.
        refresh(second).andExpect(status().isUnauthorized());
        assertThat(liveTokens(email)).isZero();
    }

    @Test
    void reuseRevokesOnlyThatFamily() throws Exception {
        String email = insertActiveUser();
        String laptop = login(email);
        String phone = login(email);
        refresh(laptop).andExpect(status().isOk());
        refresh(laptop).andExpect(status().isUnauthorized());
        refresh(phone).andExpect(status().isOk());
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String email = insertActiveUser();
        String token = login(email);
        jdbc.update("update refresh_tokens set expires_at = now() - interval '1 second' where token_hash = ?", sha256(token));
        refresh(token).andExpect(status().isUnauthorized());
    }

    @Test
    void missingOrUnknownTokenIsRejected() throws Exception {
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized());
        refresh("not-a-real-token").andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheTokenAndClearsTheCookie() throws Exception {
        String email = insertActiveUser();
        String token = login(email);

        MvcResult result = mvc.perform(post("/api/auth/logout").cookie(new Cookie(RefreshCookie.NAME, token)))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(setCookie(result)).contains("Max-Age=0", "Path=/api/auth");
        refresh(token).andExpect(status().isUnauthorized());
        assertThat(liveTokens(email)).isZero();

        // Without a cookie, logout still succeeds.
        mvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent());
    }

    @Test
    void deactivatingAUserRevokesTheirRefreshTokens() throws Exception {
        String email = insertActiveUser();
        String token = login(email);
        long id = jdbc.queryForObject("select id from users where email = ?", Long.class, email);

        mvc.perform(post("/api/admin/users/" + id + "/deactivate")
                        .with(user(PREFIX + "admin@example.com").roles("IT_ADMINISTRATOR")))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens where user_id = ? and revoked_at is null",
                Integer.class, id)).isZero();
        refresh(token).andExpect(status().isUnauthorized());
    }

    @Test
    void cookieIsSecureUnlessTheFrontendIsLocalHttp() {
        assertThat(RefreshCookie.isLocalHttp("http://localhost:5173")).isTrue();
        assertThat(RefreshCookie.isLocalHttp("http://127.0.0.1:5173")).isTrue();
        assertThat(RefreshCookie.isLocalHttp("https://localhost:5173")).isFalse();
        assertThat(RefreshCookie.isLocalHttp("https://app.example.com")).isFalse();
        assertThat(RefreshCookie.isLocalHttp("http://app.example.com")).isFalse();
    }
}
