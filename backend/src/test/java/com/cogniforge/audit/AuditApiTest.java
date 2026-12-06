package com.cogniforge.audit;

import com.cogniforge.support.AuditTrailCleanup;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.evidence.storage-dir=${java.io.tmpdir}/cogniforge-evidence-test")
@AutoConfigureMockMvc
class AuditApiTest {

    private static final String PREFIX = "audit-test-";
    private static final String REFRESH_COOKIE = "cf_refresh";
    private static final String PASSWORD = "audit-secret-passphrase-1";
    private static final String NEW_PASSWORD = "audit-secret-passphrase-2";
    private static final String CONTROL = "AUD-" + (100 + (int) (Math.random() * 899));
    private static final String FILE_CONTENT = "ref,UNIQUE-FILE-CONTENT-7f3a\n";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;

    private long mark;

    private record Browser(String access, String refresh) {
        MockHttpServletRequestBuilder sign(MockHttpServletRequestBuilder r) {
            return r.header(HttpHeaders.AUTHORIZATION, "Bearer " + access).cookie(new Cookie(REFRESH_COOKIE, refresh));
        }
    }

    @BeforeEach
    void start() {
        cleanUp();
        mark = AuditTrailCleanup.lastId(jdbc);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from evidence where control_id in (select id from controls where code like 'AUD-%')");
        jdbc.update("delete from controls where code like 'AUD-%'");
        jdbc.update("delete from users where email like ?", PREFIX + "%");
        if (mark > 0) AuditTrailCleanup.deleteAfter(jdbc, mark);
    }

    // ------------------------------------------------------------------ events are written

    @Test
    void signInsAreRecordedWithTheEmailOnlyForAnExistingAccount() throws Exception {
        String email = user("COMPLIANCE_OFFICER");
        Browser b = login(email, PASSWORD);
        failLogin(email, "wrong-" + PASSWORD);
        String stranger = PREFIX + "nobody-" + UUID.randomUUID() + "@example.com";
        failLogin(stranger, PASSWORD);
        mvc.perform(b.sign(post("/api/auth/logout"))).andExpect(status().isNoContent());

        long id = userId(email);
        assertThat(rows("auth.login.succeeded")).anySatisfy(r -> {
            assertThat(r.get("actor_user_id")).isEqualTo(id);
            assertThat(r.get("actor_role")).isEqualTo("COMPLIANCE_OFFICER");
            assertThat(r.get("outcome")).isEqualTo("SUCCESS");
        });
        List<Map<String, Object>> failures = rows("auth.login.failed");
        assertThat(failures).hasSize(2).allSatisfy(r -> assertThat(r.get("outcome")).isEqualTo("FAILURE"));
        assertThat(failures).anySatisfy(r -> {
            assertThat((String) r.get("detail")).contains(email);
            assertThat(r.get("target_id")).isEqualTo(String.valueOf(id));
        });
        assertThat(failures).anySatisfy(r -> assertThat((String) r.get("detail")).startsWith("Unknown account"));
        assertThat(allDetails()).doesNotContain(stranger);
        assertThat(rows("auth.logout")).singleElement().satisfies(r -> assertThat(r.get("actor_user_id")).isEqualTo(id));
    }

    @Test
    void accountUserAdminAndControlActionsAreRecorded() throws Exception {
        String email = user("COMPLIANCE_OFFICER");
        Browser b = login(email, PASSWORD);
        mvc.perform(b.sign(put("/api/auth/password")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword", "nope-" + PASSWORD, "newPassword", NEW_PASSWORD))))
                .andExpect(status().isBadRequest());
        mvc.perform(b.sign(put("/api/auth/password")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))))
                .andExpect(status().isNoContent());
        mvc.perform(b.sign(post("/api/auth/logout-all"))).andExpect(status().isNoContent());

        Browser admin = login(user("IT_ADMINISTRATOR"), PASSWORD);
        String invitee = PREFIX + "invitee-" + UUID.randomUUID() + "@example.com";
        mvc.perform(admin.sign(post("/api/admin/users")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", invitee, "fullName", "Audit Invitee", "role", "INTERNAL_ASSESSOR"))))
                .andExpect(status().isCreated());
        long inviteeId = userId(invitee);
        jdbc.update("update users set status = 'ACTIVE', password_hash = 'x' where id = ?", inviteeId);
        mvc.perform(admin.sign(post("/api/admin/users/{id}/deactivate", inviteeId))).andExpect(status().isOk());
        mvc.perform(admin.sign(post("/api/admin/users/{id}/activate", inviteeId))).andExpect(status().isOk());

        Browser manager = login(user("SECURITY_MANAGER"), PASSWORD);
        long control = createControl(manager);
        mvc.perform(manager.sign(put("/api/controls/{id}", control)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Audited control v2", "category", "TECHNOLOGICAL", "status", "EFFECTIVE"))))
                .andExpect(status().isOk());
        mvc.perform(manager.sign(delete("/api/controls/{id}", control))).andExpect(status().isNoContent());

        assertThat(rows("auth.password.changed")).extracting(r -> r.get("outcome")).containsExactlyInAnyOrder("FAILURE", "SUCCESS");
        assertThat(rows("auth.logout_all")).hasSize(1);
        assertThat(rows("user.invited")).singleElement().satisfies(r -> {
            assertThat(r.get("actor_role")).isEqualTo("IT_ADMINISTRATOR");
            assertThat(r.get("target_id")).isEqualTo(String.valueOf(inviteeId));
        });
        assertThat(rows("user.role_assigned")).singleElement()
                .satisfies(r -> assertThat((String) r.get("detail")).contains("INTERNAL_ASSESSOR"));
        assertThat(rows("user.deactivated")).hasSize(1);
        assertThat(rows("user.activated")).hasSize(1);
        assertThat(rows("control.created")).singleElement().satisfies(r -> {
            assertThat(r.get("target_type")).isEqualTo("control");
            assertThat((String) r.get("detail")).contains(CONTROL);
        });
        assertThat(rows("control.changed")).hasSize(1);
        assertThat(rows("control.deleted")).hasSize(1);
    }

    @Test
    void evidenceFilesAndReportsAreRecordedWithoutTheFileContent() throws Exception {
        Browser manager = login(user("SECURITY_MANAGER"), PASSWORD);
        long control = createControl(manager);
        MvcResult created = mvc.perform(manager.sign(post("/api/evidence")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("controlId", control, "title", "Audit evidence",
                                "evidenceType", "REPORT", "collectedOn", LocalDate.now().toString(),
                                "validUntil", LocalDate.now().plusDays(90).toString()))))
                .andExpect(status().isCreated()).andReturn();
        long evidence = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
        mvc.perform(manager.sign(multipart("/api/evidence/{id}/file", evidence)
                        .file(new MockMultipartFile("file", "proof.csv", "text/csv", FILE_CONTENT.getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isOk());
        mvc.perform(manager.sign(get("/api/evidence/{id}/file", evidence))).andExpect(status().isOk());
        mvc.perform(manager.sign(get("/api/reports/readiness")).param("framework", "ISO27001")).andExpect(status().isOk());

        assertThat(rows("evidence.submitted")).hasSize(1);
        assertThat(rows("evidence.file.uploaded")).singleElement()
                .satisfies(r -> assertThat((String) r.get("detail")).contains("proof.csv"));
        assertThat(rows("evidence.file.downloaded")).hasSize(1);
        assertThat(rows("report.generated")).hasSize(1);
        assertThat(allDetails()).doesNotContain("UNIQUE-FILE-CONTENT");
    }

    @Test
    void eventsKeepTheActorNameAndEmailFromWhenTheyWereWritten() throws Exception {
        String oldEmail = user("SECURITY_MANAGER");
        long id = userId(oldEmail);
        Browser before = login(oldEmail, PASSWORD);
        mvc.perform(before.sign(put("/api/auth/me")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("fullName", "Renamed Person")))).andExpect(status().isOk());
        String newEmail = PREFIX + "renamed-" + UUID.randomUUID() + "@example.com";
        jdbc.update("update users set email = ? where id = ?", newEmail, id);
        Browser after = login(newEmail, PASSWORD);

        assertThat(rows("auth.login.succeeded")).extracting(r -> r.get("actor_name"), r -> r.get("actor_email"),
                        r -> r.get("actor_user_id"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Audit Tester", oldEmail, id),
                        org.assertj.core.groups.Tuple.tuple("Renamed Person", newEmail, id));
        mvc.perform(after.sign(get("/api/audit")).param("actor", String.valueOf(id)).param("type", "auth.login.succeeded"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].actorName").value("Renamed Person"))
                .andExpect(jsonPath("$[0].actorEmail").value(newEmail))
                .andExpect(jsonPath("$[1].actorName").value("Audit Tester"))
                .andExpect(jsonPath("$[1].actorEmail").value(oldEmail))
                .andExpect(jsonPath("$[1].actorUserId").value(id));
        mvc.perform(after.sign(get("/api/audit")).param("actor", String.valueOf(id)).param("q", "Audit Tester"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].actorName").value("Audit Tester"));
    }

    @Test
    void failedSignInsHaveNoActorSnapshot() throws Exception {
        failLogin(user("COMPLIANCE_OFFICER"), "wrong-" + PASSWORD);
        assertThat(rows("auth.login.failed")).singleElement().satisfies(r -> {
            assertThat(r.get("actor_user_id")).isNull();
            assertThat(r.get("actor_name")).isNull();
            assertThat(r.get("actor_email")).isNull();
        });
    }

    // ------------------------------------------------------------------ sensitive values

    @Test
    void passwordsTokensAndHashesNeverReachTheTrail() throws Exception {
        String email = user("SECURITY_MANAGER");
        Browser b = login(email, PASSWORD);
        failLogin(email, NEW_PASSWORD);
        mvc.perform(b.sign(put("/api/auth/password")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))))
                .andExpect(status().isNoContent());
        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        MvcResult invite = mvc.perform(login(user("IT_ADMINISTRATOR"), PASSWORD).sign(post("/api/admin/users"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", PREFIX + "inv-" + UUID.randomUUID() + "@example.com",
                                "fullName", "Token Holder", "role", "SECURITY_OFFICER"))))
                .andExpect(status().isCreated()).andReturn();
        String inviteToken = JsonPath.read(invite.getResponse().getContentAsString(), "$.invitationToken");

        String everything = jdbc.queryForList("""
                select concat_ws('|', actor_role, event_type, target_type, target_id, outcome, detail)
                from audit_events where id > ?""", String.class, mark).toString();
        assertThat(everything).contains("auth.login.failed", "auth.password.changed")
                .doesNotContain(PASSWORD, NEW_PASSWORD, b.access(), b.refresh(), hash, inviteToken)
                .doesNotContain("$2a$", "$2b$", "Bearer ");
    }

    // ------------------------------------------------------------------ append-only

    @Test
    void theDatabaseRejectsUpdateDeleteAndTruncate() throws Exception {
        login(user("COMPLIANCE_OFFICER"), PASSWORD);
        Long id = jdbc.queryForObject("select max(id) from audit_events", Long.class);

        assertThatThrownBy(() -> jdbc.update("update audit_events set detail = 'tampered' where id = ?", id))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageStartingWith(rejected("UPDATE"));
        assertThatThrownBy(() -> jdbc.update("delete from audit_events where id = ?", id))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageStartingWith(rejected("DELETE"));
        assertThatThrownBy(() -> jdbc.execute("truncate audit_events"))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageStartingWith(rejected("TRUNCATE"));
        assertThat(jdbc.queryForObject("select count(*) from audit_events where id = ? and detail is distinct from 'tampered'",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void theApiOnlyReadsAndOnlyForAuditReaders() throws Exception {
        Browser admin = login(user("IT_ADMINISTRATOR"), PASSWORD);
        long before = count();
        for (MockHttpServletRequestBuilder r : List.of(post("/api/audit"), put("/api/audit"), delete("/api/audit"),
                delete("/api/audit/{id}", 1), put("/api/audit/{id}", 1))) {
            int code = mvc.perform(admin.sign(r).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getResponse().getStatus();
            assertThat(code).as(r.toString()).isBetween(400, 499);
        }
        assertThat(count()).isEqualTo(before);

        Browser officer = login(user("SECURITY_OFFICER"), PASSWORD);
        mvc.perform(officer.sign(get("/api/audit"))).andExpect(status().isForbidden());

        String managerEmail = user("SECURITY_MANAGER");
        Browser manager = login(managerEmail, PASSWORD);
        long managerId = userId(managerEmail);
        mvc.perform(manager.sign(get("/api/audit")).param("type", "auth.login.succeeded")
                        .param("actor", String.valueOf(managerId)).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].eventType").value("auth.login.succeeded"))
                .andExpect(jsonPath("$[0].actorUserId").value(managerId));
        mvc.perform(manager.sign(get("/api/audit")).param("type", "not.a.type")).andExpect(status().isBadRequest());
        mvc.perform(manager.sign(get("/api/audit")).param("q", "%").param("from", "2999-01-01T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void applicationCodeHasNoPathThatChangesOrRemovesEvents() throws IOException {
        for (Method m : AuditService.class.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers())) {
                assertThat(m.getName()).doesNotContainIgnoringCase("update").doesNotContainIgnoringCase("delete")
                        .doesNotContainIgnoringCase("remove").doesNotContainIgnoringCase("purge");
            }
        }
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            List<Path> offenders = files.filter(p -> p.toString().endsWith(".java")).filter(p -> {
                try {
                    String code = Files.readString(p).toLowerCase().replaceAll("\\s+", " ");
                    return Stream.of("update audit_events", "delete from audit_events", "truncate audit_events",
                            "truncate table audit_events", "audit_test_cleanup").anyMatch(code::contains);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }).toList();
            assertThat(offenders).isEmpty();
        }
        assertThat(Arrays.stream(AuditController.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .allMatch(m -> m.isAnnotationPresent(org.springframework.web.bind.annotation.GetMapping.class))).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private String user(String role) {
        String email = PREFIX + UUID.randomUUID() + "@example.com";
        jdbc.update("insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Audit Tester', id, 'ACTIVE', ? from roles where name = ?", email, encoder.encode(PASSWORD), role);
        return email;
    }

    private long userId(String email) {
        return jdbc.queryForObject("select id from users where email = ?", Long.class, email);
    }

    private static String address() {
        return "10.253." + (int) (Math.random() * 250) + "." + (1 + (int) (Math.random() * 250));
    }

    private Browser login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(r -> { r.setRemoteAddr(address()); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn();
        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        return new Browser(JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken"),
                cookie.substring(REFRESH_COOKIE.length() + 1, cookie.indexOf(';')));
    }

    private void failLogin(String email, String password) throws Exception {
        mvc.perform(post("/api/auth/login").with(r -> { r.setRemoteAddr(address()); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isUnauthorized());
    }

    private long createControl(Browser b) throws Exception {
        MvcResult r = mvc.perform(b.sign(post("/api/controls")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", CONTROL, "name", "Audited control",
                                "category", "TECHNOLOGICAL"))))
                .andExpect(status().isCreated()).andReturn();
        return ((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.id")).longValue();
    }

    private List<Map<String, Object>> rows(String type) {
        return jdbc.queryForList("select * from audit_events where id > ? and event_type = ? order by id", mark, type);
    }

    private String allDetails() {
        return jdbc.queryForList("select coalesce(detail, '') from audit_events where id > ?", String.class, mark).toString();
    }

    private static String rejected(String op) {
        return "ERROR: audit_events is append-only: " + op + " is not allowed";
    }

    private long count() {
        return jdbc.queryForObject("select count(*) from audit_events", Long.class);
    }
}
