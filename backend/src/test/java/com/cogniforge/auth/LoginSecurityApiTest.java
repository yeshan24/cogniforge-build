package com.cogniforge.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LoginSecurityApiTest {

    private static final String PREFIX = "loginsec-test-";
    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Value("${app.cors.allowed-origin}")
    String allowedOrigin;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }

    /** Each test uses its own client address, so the limiter's state does not leak between tests. */
    private static String newAddress() {
        return "10.%d.%d.%d".formatted((int) (Math.random() * 250), (int) (Math.random() * 250), (int) (Math.random() * 250));
    }

    private static String newEmail() {
        return PREFIX + UUID.randomUUID() + "@example.com";
    }

    private void insertActiveUser(String email) {
        jdbc.update("insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Login Tester', id, 'ACTIVE', ? from roles where name = 'SECURITY_OFFICER'",
                email, encoder.encode(PASSWORD));
    }

    private ResultActions login(String address, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login")
                .with(r -> { r.setRemoteAddr(address); return r; })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    @Test
    void successfulLoginReturnsRoleAndName() throws Exception {
        String email = newEmail();
        insertActiveUser(email);
        login(newAddress(), email, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("SECURITY_OFFICER"))
                .andExpect(jsonPath("$.fullName").value("Login Tester"));
    }

    @Test
    void accountIsLockedAfterFiveFailuresEvenWithTheRightPassword() throws Exception {
        String email = newEmail();
        String address = newAddress();
        insertActiveUser(email);
        for (int i = 0; i < 5; i++) {
            login(address, email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login(address, email, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.message").value("Too many sign-in attempts. Try again later."));
        // The lock follows the account, not only the address.
        login(newAddress(), email, PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void successfulLoginClearsTheAccountCount() throws Exception {
        String email = newEmail();
        String address = newAddress();
        insertActiveUser(email);
        for (int i = 0; i < 4; i++) {
            login(address, email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login(address, email, PASSWORD).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) {
            login(address, email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login(address, email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void addressIsLimitedAcrossAccounts() throws Exception {
        String address = newAddress();
        for (int i = 0; i < 20; i++) {
            login(address, newEmail(), "wrong-password").andExpect(status().isUnauthorized());
        }
        login(address, newEmail(), "wrong-password").andExpect(status().isTooManyRequests());
    }

    @Test
    void errorBodiesCarryTheReasonButNoStackTrace() throws Exception {
        login(newAddress(), newEmail(), "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }

    @Test
    void securityHeadersAreSet() throws Exception {
        mvc.perform(get("/api/controls"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().exists("Permissions-Policy"));
    }

    @Test
    void corsAllowsOnlyTheConfiguredOrigin() throws Exception {
        mvc.perform(options("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, allowedOrigin)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, allowedOrigin));
        mvc.perform(options("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
