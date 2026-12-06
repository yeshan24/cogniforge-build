package com.cogniforge;

import com.cogniforge.actions.ActionService;
import com.cogniforge.auth.AuthDtos.CreateUserRequest;
import com.cogniforge.auth.AuthService;
import com.cogniforge.auth.JwtService;
import com.cogniforge.auth.UserRepository;
import com.cogniforge.compliance.AssessmentService;
import com.cogniforge.controls.ControlDtos.CreateControlRequest;
import com.cogniforge.controls.ControlService;
import com.cogniforge.controls.FrameworkService;
import com.cogniforge.controls.FrameworkService.FrameworkInput;
import com.cogniforge.controls.FrameworkService.RequirementInput;
import com.cogniforge.evidence.EvidenceFileStore;
import com.cogniforge.evidence.EvidenceService;
import com.cogniforge.evidence.EvidenceService.NewEvidence;
import com.cogniforge.policy.PolicyService;
import com.cogniforge.policy.PolicyService.NewPolicy;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.servlet.error.BasicErrorController;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Calls every REST endpoint as an anonymous caller and as each of the six roles, and compares the
 * HTTP status with src/test/resources/authorization-matrix.txt. Endpoints are discovered from
 * Spring's request mappings, so a new endpoint without a table row fails the build.
 *
 * Every call carries valid input and fresh fixtures where the operation changes state, so an
 * allowed call returns its success status and a 400 or 409 cannot hide a missing 403. The users
 * and data are created here and removed before and after each test. Requests run through the real
 * JWT filter with tokens issued for real users in the test database.
 */
@SpringBootTest(properties = "app.evidence.storage-dir=${java.io.tmpdir}/cogniforge-evidence-test")
@AutoConfigureMockMvc
class AuthorizationMatrixTest {

    private static final String TABLE = "/authorization-matrix.txt";
    private static final List<String> ROLES = List.of("SECURITY_MANAGER", "SECURITY_OFFICER", "IT_ADMINISTRATOR",
            "COMPLIANCE_OFFICER", "INTERNAL_ASSESSOR", "EXECUTIVE_REVIEWER");
    private static final String PREFIX = "authz-matrix-";
    private static final String PASSWORD = "Matrix-Pass-2026!";
    private static final String NEW_PASSWORD = "Matrix-Pass-2027!";
    private static final String BASE_FRAMEWORK = "AZT_BASE";
    private static final String SEEDED_FRAMEWORK = "ISO27001";
    private static final byte[] CSV = "control,result\nAZT,ok\n".getBytes(StandardCharsets.UTF_8);

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired AuthService auth;
    @Autowired FrameworkService frameworks;
    @Autowired ControlService controls;
    @Autowired AssessmentService assessments;
    @Autowired ActionService actions;
    @Autowired PolicyService policies;
    @Autowired EvidenceService evidence;
    @Autowired EvidenceFileStore files;

    private static String passwordHash;

    private final AtomicInteger seq = new AtomicInteger();
    private final Map<String, String> tokens = new HashMap<>();
    private final Map<String, Long> userIds = new HashMap<>();
    private final LocalDate today = LocalDate.now();

    private long frameworkId;
    private long requirementId;
    private long controlId;
    private long assessmentId;
    private long itemId;
    private long gapId;
    private long actionId;
    private long policyId;
    private long evidenceId;

    /** One row of the table: expected[0] is anonymous, then the roles in the order of ROLES. */
    record Row(String endpoint, String access, int[] expected) {
        boolean isPublic() { return access.equals("PUBLIC"); }
        boolean isAbsent() { return access.equals("ABSENT"); }
    }

    /** Builds the request for one call, creating whatever fresh state the call consumes. role is null for anonymous. */
    @FunctionalInterface
    interface Call {
        MockHttpServletRequestBuilder build(String role) throws Exception;
    }

    // ---------------------------------------------------------------- tests

    @Test
    void everyEndpointHasExactlyOneTableRowAndARequest() throws Exception {
        Set<String> discovered = discoveredEndpoints();
        Map<String, Row> table = table();
        Set<String> mapped = new TreeSet<>();
        Set<String> absent = new TreeSet<>();
        table.values().forEach(row -> (row.isAbsent() ? absent : mapped).add(row.endpoint()));

        assertThat(discovered).as("REST endpoints").isNotEmpty();
        assertThat(mapped)
                .as("authorization-matrix.txt must have a row for every endpoint and no row for a removed one")
                .isEqualTo(discovered);
        assertThat(discovered).as("endpoints the table lists as ABSENT").doesNotContainAnyElementsOf(absent);
        assertThat(new TreeSet<>(calls().keySet()))
                .as("AuthorizationMatrixTest.calls() must build a request for every mapped table row")
                .isEqualTo(mapped);

        for (Row row : table.values()) {
            assertThat(row.expected()[0] == 401)
                    .as("%s: anonymous must get 401 unless the row is PUBLIC", row.endpoint())
                    .isEqualTo(!row.isPublic());
        }
    }

    @Test
    void everyCallerGetsTheStatusTheMatrixExpects() throws Exception {
        createUsersAndFixtures();
        Map<String, Call> calls = calls();
        List<String> mismatches = new ArrayList<>();

        for (Row row : table().values()) {
            Call call = row.isAbsent() ? unmapped(row.endpoint()) : calls.get(row.endpoint());
            assertThat(call).as("request for %s", row.endpoint()).isNotNull();
            for (int i = 0; i <= ROLES.size(); i++) {
                String role = i == 0 ? null : ROLES.get(i - 1);
                MockHttpServletRequestBuilder request = call.build(role);
                if (role != null) {
                    request.header("Authorization", "Bearer " + tokens.get(role));
                }
                MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
                if (response.getStatus() != row.expected()[i]) {
                    String body = response.getContentAsString();
                    mismatches.add(String.format("%-60s %-18s expected %d, got %d %s", row.endpoint(),
                            role == null ? "anonymous" : role, row.expected()[i], response.getStatus(),
                            body.length() > 120 ? body.substring(0, 120) : body));
                }
            }
        }

        assertThat(mismatches).as("calls whose status differs from authorization-matrix.txt").isEmpty();
    }

    // ---------------------------------------------------------------- discovery and table

    /** "METHOD /path" for every handler method, with "?param" when the mapping has a params condition. */
    private Set<String> discoveredEndpoints() {
        Set<String> endpoints = new TreeSet<>();
        for (RequestMappingInfoHandlerMapping mapping
                : context.getBeansOfType(RequestMappingInfoHandlerMapping.class).values()) {
            mapping.getHandlerMethods().forEach((info, handler) -> {
                // Spring Boot's error page: not an API endpoint, and permitted for every caller.
                if (BasicErrorController.class.isAssignableFrom(handler.getBeanType())) {
                    return;
                }
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                List<String> verbs = methods.isEmpty() ? List.of("ANY")
                        : methods.stream().map(Enum::name).toList();
                String params = info.getParamsCondition().getExpressions().stream()
                        .map(Object::toString).sorted().collect(Collectors.joining("&"));
                for (String pattern : info.getPatternValues()) {
                    for (String verb : verbs) {
                        endpoints.add(verb + " " + pattern + (params.isEmpty() ? "" : "?" + params));
                    }
                }
            });
        }
        return endpoints;
    }

    private static Map<String, Row> table() throws IOException {
        Map<String, Row> rows = new LinkedHashMap<>();
        try (InputStream in = AuthorizationMatrixTest.class.getResourceAsStream(TABLE)) {
            assertThat(in).as(TABLE).isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String text = line.strip();
                if (text.isEmpty() || text.startsWith("#")) {
                    continue;
                }
                String[] t = text.split("\\s+");
                assertThat(t).as("table line: %s", line).hasSize(3 + 1 + ROLES.size());
                assertThat(t[0]).as("access in: %s", line).isIn("PUBLIC", "AUTH", "ABSENT");
                int[] expected = new int[1 + ROLES.size()];
                for (int i = 0; i < expected.length; i++) {
                    expected[i] = Integer.parseInt(t[3 + i]);
                }
                String endpoint = t[1] + " " + t[2];
                Row previous = rows.put(endpoint, new Row(endpoint, t[0], expected));
                assertThat(previous).as("duplicate table row for %s", endpoint).isNull();
            }
        }
        return rows;
    }

    // ---------------------------------------------------------------- requests, one per endpoint

    private Map<String, Call> calls() {
        Map<String, Call> c = new HashMap<>();

        // Sign-in and invitations
        c.put("POST /api/auth/login", r -> body(post("/api/auth/login"),
                Map.of("email", newUserEmail("ACTIVE"), "password", PASSWORD)));
        c.put("POST /api/auth/refresh", r -> post("/api/auth/refresh").cookie(refreshCookie()));
        c.put("POST /api/auth/activate", r -> body(post("/api/auth/activate"),
                Map.of("token", invitationToken(), "password", NEW_PASSWORD)));
        c.put("POST /api/auth/logout", r -> post("/api/auth/logout").cookie(refreshCookie()));

        // Actuator
        c.put("GET /actuator/health", r -> get("/actuator/health"));
        c.put("GET /actuator/health/**", r -> get("/actuator/health/db"));

        // Own account
        c.put("GET /api/auth/me", r -> get("/api/auth/me"));
        c.put("PUT /api/auth/me", r -> body(put("/api/auth/me"), Map.of("fullName", "Matrix User")));
        c.put("PUT /api/auth/password", r -> {
            resetPassword(r);
            return body(put("/api/auth/password"), Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD));
        });
        c.put("GET /api/auth/sessions", r -> get("/api/auth/sessions"));
        c.put("DELETE /api/auth/sessions/{id}", r -> delete("/api/auth/sessions/{id}", newSession(r)));
        c.put("POST /api/auth/logout-all", r -> post("/api/auth/logout-all"));
        c.put("GET /api/users", r -> get("/api/users"));

        c.put("GET /api/audit", r -> get("/api/audit").param("limit", "5"));

        // User administration
        c.put("GET /api/admin/users", r -> get("/api/admin/users"));
        c.put("POST /api/admin/users", r -> body(post("/api/admin/users"), Map.of(
                "email", PREFIX + "new" + seq.incrementAndGet() + "@example.com",
                "fullName", "Matrix Invitee", "role", "INTERNAL_ASSESSOR")));
        c.put("POST /api/admin/users/{id}/deactivate", r ->
                post("/api/admin/users/{id}/deactivate", newUserId("ACTIVE")));
        c.put("POST /api/admin/users/{id}/activate", r ->
                post("/api/admin/users/{id}/activate", newUserId("DISABLED")));

        // Frameworks and requirements
        c.put("GET /api/frameworks", r -> get("/api/frameworks"));
        c.put("GET /api/frameworks/{code}", r -> get("/api/frameworks/{code}", BASE_FRAMEWORK));
        c.put("GET /api/frameworks/{code}/requirements", r ->
                get("/api/frameworks/{code}/requirements", BASE_FRAMEWORK));
        c.put("POST /api/frameworks", r -> body(post("/api/frameworks"), Map.of(
                "code", "AZT_F" + seq.incrementAndGet(), "name", "Matrix framework", "version", "1")));
        c.put("PUT /api/frameworks/{code}", r -> body(put("/api/frameworks/{code}", BASE_FRAMEWORK),
                Map.of("name", "Matrix framework", "version", "2")));
        c.put("POST /api/frameworks/{code}/archive", r ->
                post("/api/frameworks/{code}/archive", newFramework()));
        c.put("POST /api/frameworks/{code}/requirements", r ->
                body(post("/api/frameworks/{code}/requirements", BASE_FRAMEWORK),
                        Map.of("clauseRef", "AZT-R" + seq.incrementAndGet(), "title", "Matrix requirement")));
        c.put("POST /api/frameworks/{code}/requirements/import", r ->
                multipart("/api/frameworks/{code}/requirements/import", BASE_FRAMEWORK)
                        .file(new MockMultipartFile("file", "requirements.csv", "text/csv",
                                ("id,title\nAZT-I" + seq.incrementAndGet() + ",Imported\n")
                                        .getBytes(StandardCharsets.UTF_8))));
        c.put("GET /api/requirements", r -> get("/api/requirements").param("framework", SEEDED_FRAMEWORK));
        c.put("GET /api/requirements/{id}", r -> get("/api/requirements/{id}", requirementId));

        // Controls
        c.put("GET /api/controls", r -> get("/api/controls"));
        c.put("GET /api/controls/next-code", r -> get("/api/controls/next-code"));
        c.put("GET /api/controls/mappings", r -> get("/api/controls/mappings"));
        c.put("GET /api/controls/{id}", r -> get("/api/controls/{id}", controlId));
        c.put("POST /api/controls", r -> body(post("/api/controls"), Map.of(
                "code", controlCode(), "name", "Matrix control", "category", "TECHNOLOGICAL", "status", "PLANNED")));
        c.put("PUT /api/controls/{id}", r -> body(put("/api/controls/{id}", controlId),
                Map.of("name", "Matrix control", "category", "TECHNOLOGICAL", "status", "EFFECTIVE")));
        c.put("DELETE /api/controls/{id}", r -> delete("/api/controls/{id}", newControl()));
        c.put("GET /api/controls/{controlId}/links", r -> get("/api/controls/{id}/links", controlId));
        c.put("PUT /api/controls/{controlId}/policies", r -> body(put("/api/controls/{id}/policies", controlId),
                Map.of("policyIds", List.of(policyId))));
        c.put("GET /api/controls/{controlId}/requirements", r -> get("/api/controls/{id}/requirements", controlId));
        c.put("PUT /api/controls/{controlId}/requirements", r ->
                body(put("/api/controls/{id}/requirements", controlId), Map.of("requirementIds", List.of(requirementId))));

        // Assessments and gaps
        c.put("GET /api/assessments", r -> get("/api/assessments"));
        c.put("GET /api/assessments/{id}", r -> get("/api/assessments/{id}", assessmentId));
        c.put("GET /api/assessments/{id}/checklist", r -> get("/api/assessments/{id}/checklist", assessmentId));
        c.put("GET /api/assessments/gaps", r -> get("/api/assessments/gaps"));
        c.put("GET /api/assessments/gaps/open", r -> get("/api/assessments/gaps/open"));
        c.put("POST /api/assessments", r -> body(post("/api/assessments"),
                Map.of("title", "Matrix assessment", "frameworkId", frameworkId)));
        c.put("PUT /api/assessments/{assessmentId}/checklist/{itemId}", r ->
                body(put("/api/assessments/{a}/checklist/{i}", assessmentId, itemId), Map.of("result", "PASS")));

        // Corrective actions
        c.put("GET /api/actions", r -> get("/api/actions"));
        c.put("GET /api/actions?gapId", r -> get("/api/actions").param("gapId", String.valueOf(gapId)));
        c.put("GET /api/actions/{id}", r -> get("/api/actions/{id}", actionId));
        c.put("POST /api/actions", r -> body(post("/api/actions"), Map.of(
                "gapId", gapId, "title", "Matrix action", "dueDate", today.plusDays(30).toString())));
        c.put("PUT /api/actions/{id}/status", r ->
                body(put("/api/actions/{id}/status", newAction()), Map.of("status", "IN_PROGRESS")));

        // Evidence
        c.put("GET /api/evidence", r -> get("/api/evidence"));
        c.put("GET /api/evidence/{id}", r -> get("/api/evidence/{id}", evidenceId));
        c.put("GET /api/evidence/{id}/file", r -> get("/api/evidence/{id}/file", evidenceId));
        c.put("GET /api/evidence/control/{controlId}", r -> get("/api/evidence/control/{id}", controlId));
        c.put("GET /api/evidence/supported-count", r -> get("/api/evidence/supported-count"));
        c.put("POST /api/evidence", r -> body(post("/api/evidence"), Map.of(
                "controlId", controlId, "title", "Matrix evidence", "evidenceType", "REPORT",
                "collectedOn", today.toString(), "validUntil", today.plusDays(30).toString())));
        c.put("POST /api/evidence/{id}/file", r -> multipart("/api/evidence/{id}/file", evidenceId)
                .file(new MockMultipartFile("file", "matrix.csv", "text/csv", CSV)));
        c.put("PUT /api/evidence/{id}/review", r ->
                body(put("/api/evidence/{id}/review", newEvidence()), Map.of("decision", "APPROVED")));

        // Policies
        c.put("GET /api/policies", r -> get("/api/policies"));
        c.put("GET /api/policies/summary", r -> get("/api/policies/summary"));
        c.put("GET /api/policies/approvals", r -> get("/api/policies/approvals"));
        c.put("GET /api/policies/{id}", r -> get("/api/policies/{id}", policyId));
        c.put("POST /api/policies", r -> body(post("/api/policies"), Map.of(
                "title", "Authz matrix policy " + seq.incrementAndGet(), "category", "Security",
                "effectiveDate", today.toString(), "expiryDate", today.plusYears(1).toString())));
        c.put("POST /api/policies/{id}/versions", r ->
                body(post("/api/policies/{id}/versions", newPolicyVersion(3)[0]), Map.of(
                        "version", "2.0", "changeNote", "Matrix change",
                        "effectiveDate", today.toString(), "expiryDate", today.plusYears(1).toString())));
        c.put("POST /api/policies/versions/{versionId}/submit", r ->
                post("/api/policies/versions/{id}/submit", newPolicyVersion(0)[1]));
        c.put("PUT /api/policies/{id}/controls", r ->
                body(put("/api/policies/{id}/controls", policyId), Map.of("controlIds", List.of(controlId))));
        c.put("POST /api/policies/versions/{versionId}/review", r ->
                body(post("/api/policies/versions/{id}/review", newPolicyVersion(1)[1]), Map.of("decision", "APPROVE")));
        c.put("POST /api/policies/versions/{versionId}/publish", r ->
                post("/api/policies/versions/{id}/publish", newPolicyVersion(2)[1]));

        // Dashboard and reports
        c.put("GET /api/dashboard/readiness/{framework}", r ->
                get("/api/dashboard/readiness/{f}", SEEDED_FRAMEWORK));
        c.put("GET /api/reports/{type}", r -> get("/api/reports/{type}", "readiness").param("framework", SEEDED_FRAMEWORK));

        return c;
    }

    /** A plain request to a path that must not be mapped, such as an actuator endpoint that is not exposed. */
    private static Call unmapped(String endpoint) {
        String[] parts = endpoint.split(" ");
        return r -> request(HttpMethod.valueOf(parts[0]), parts[1]);
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    // ---------------------------------------------------------------- fixtures

    private void createUsersAndFixtures() throws Exception {
        if (passwordHash == null) {
            passwordHash = encoder.encode(PASSWORD);
        }
        for (String role : ROLES) {
            String email = PREFIX + role.toLowerCase().replace('_', '-') + "@example.com";
            userIds.put(role, insertUser(email, role, "ACTIVE"));
            tokens.put(role, jwt.issue(users.findByEmailIgnoreCase(email).orElseThrow()));
        }
        long manager = userIds.get("SECURITY_MANAGER");

        frameworkId = frameworks.create(new FrameworkInput(BASE_FRAMEWORK, "Matrix framework", "1", null),
                email("SECURITY_MANAGER")).id();
        requirementId = frameworks.addRequirement(BASE_FRAMEWORK,
                new RequirementInput("AZT-1", "Matrix requirement", null, null)).id();
        controlId = newControl();

        assessmentId = assessments.create("Matrix assessment", frameworkId, manager);
        itemId = firstItem(assessmentId);
        // A separate assessment holds the open gap, so recording PASS above cannot resolve it.
        long gapAssessment = assessments.create("Matrix gap assessment", frameworkId, manager);
        long gapItem = firstItem(gapAssessment);
        assessments.record(gapAssessment, gapItem, "FAIL", manager);
        gapId = jdbc.queryForObject("select id from compliance_gaps where checklist_item_id = ?", Long.class, gapItem);
        actionId = newAction();

        policyId = newPolicyVersion(0)[0];
        evidenceId = newEvidence();
        evidence.attachFile(evidenceId, new MockMultipartFile("file", "matrix.csv", "text/csv", CSV));
    }

    private long insertUser(String email, String role, String status) {
        return jdbc.queryForObject(
                "insert into users (email, full_name, role_id, status, password_hash) " +
                "select ?, 'Matrix User', id, ?, ? from roles where name = ? returning id",
                Long.class, email, status, passwordHash, role);
    }

    private String email(String role) {
        return jdbc.queryForObject("select email from users where id = ?", String.class, userIds.get(role));
    }

    private String newUserEmail(String status) {
        String email = PREFIX + "user" + seq.incrementAndGet() + "@example.com";
        insertUser(email, "SECURITY_OFFICER", status);
        return email;
    }

    private long newUserId(String status) {
        return jdbc.queryForObject("select id from users where email = ?", Long.class, newUserEmail(status));
    }

    private Cookie refreshCookie() {
        return new Cookie("cf_refresh", auth.login(newUserEmail("ACTIVE"), PASSWORD).refreshToken());
    }

    private String invitationToken() {
        return auth.invite(new CreateUserRequest(PREFIX + "invitee" + seq.incrementAndGet() + "@example.com",
                "Matrix Invitee", "INTERNAL_ASSESSOR")).invitationToken();
    }

    private void resetPassword(String role) {
        if (role != null) {
            jdbc.update("update users set password_hash = ? where id = ?", passwordHash, userIds.get(role));
        }
    }

    /** A live session (refresh token family) of the caller; a random id for anonymous callers. */
    private String newSession(String role) {
        UUID family = UUID.randomUUID();
        if (role != null) {
            String hash = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
            jdbc.update("insert into refresh_tokens (user_id, family_id, token_hash, expires_at) " +
                    "values (?, ?, ?, now() + interval '1 day')", userIds.get(role), family, hash);
        }
        return family.toString();
    }

    private String newFramework() {
        return frameworks.create(new FrameworkInput("AZT_F" + seq.incrementAndGet(), "Matrix framework", "1", null),
                email("SECURITY_MANAGER")).code();
    }

    private String controlCode() {
        return String.format("AZT-C%04d", seq.incrementAndGet());
    }

    private long newControl() {
        return controls.create(new CreateControlRequest(controlCode(), "Matrix control", "TECHNOLOGICAL",
                "PLANNED", null, null, null)).id();
    }

    private long firstItem(long assessment) {
        return jdbc.queryForObject("select min(id) from checklist_items where assessment_id = ?", Long.class, assessment);
    }

    private long newAction() {
        return actions.create(gapId, "Matrix action", null, null, today.plusDays(30), userIds.get("SECURITY_MANAGER"));
    }

    /** Evidence submitted by the officer, so the manager and assessor may review it. */
    private long newEvidence() {
        return evidence.submit(new NewEvidence(controlId, "Matrix evidence", "REPORT", today, today.plusDays(30),
                null, null), userIds.get("SECURITY_OFFICER"));
    }

    /**
     * A new policy written by the officer (so the manager and reviewer may review it), with its first
     * version taken to stage 0 draft, 1 submitted, 2 approved or 3 published. Returns {policyId, versionId}.
     */
    private long[] newPolicyVersion(int stage) {
        long author = userIds.get("SECURITY_OFFICER");
        long id = policies.create(new NewPolicy("Authz matrix policy " + seq.incrementAndGet(), "Security",
                today, today.plusYears(1), null, null, null, null), author);
        long version = jdbc.queryForObject("select id from policy_versions where policy_id = ?", Long.class, id);
        if (stage >= 1) policies.submit(version);
        if (stage >= 2) policies.review(version, "APPROVE", null, userIds.get("SECURITY_MANAGER"));
        if (stage >= 3) policies.publish(version);
        return new long[] {id, version};
    }

    // ---------------------------------------------------------------- cleanup

    @BeforeEach
    @AfterEach
    void cleanUp() {
        String testUsers = "(select id from users where email like '" + PREFIX + "%')";
        String items = "(select ci.id from checklist_items ci join assessments a on a.id = ci.assessment_id " +
                "where a.created_by in " + testUsers + ")";
        String testFrameworks = "(select id from frameworks where code like 'AZT\\_%' or created_by in " + testUsers + ")";

        jdbc.queryForList("select stored_name from evidence where stored_name is not null and submitted_by in "
                + testUsers, String.class).forEach(files::delete);
        jdbc.update("delete from evidence where submitted_by in " + testUsers + " or reviewed_by in " + testUsers);
        jdbc.update("delete from corrective_actions where created_by in " + testUsers + " or assignee_id in " + testUsers +
                " or gap_id in (select id from compliance_gaps where checklist_item_id in " + items + ")");
        jdbc.update("delete from compliance_gaps where checklist_item_id in " + items);
        jdbc.update("delete from assessments where created_by in " + testUsers);
        jdbc.update("delete from policy_versions where author_id in " + testUsers + " or reviewer_id in " + testUsers +
                " or policy_id in (select id from policies where owner_id in " + testUsers + ")");
        jdbc.update("delete from policies where owner_id in " + testUsers);
        jdbc.update("delete from controls where code like 'AZT-%'");
        jdbc.update("delete from requirements where framework_id in " + testFrameworks);
        jdbc.update("delete from framework_sections where framework_id in " + testFrameworks);
        jdbc.update("delete from frameworks where code like 'AZT\\_%' or created_by in " + testUsers);
        jdbc.update("delete from users where email like ?", PREFIX + "%");
    }
}
