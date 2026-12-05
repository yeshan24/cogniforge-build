package com.cogniforge.evidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// List, detail, file upload and download. Files go to a temp directory with a small size limit.
@SpringBootTest(properties = {
        "app.evidence.storage-dir=${java.io.tmpdir}/cogniforge-evidence-test",
        "app.evidence.max-file-size=2KB"})
@AutoConfigureMockMvc
class EvidenceScreensApiTest {

    private static final String PREFIX = "Evidence screen test ";
    private static final String OFFICER = "evstest-officer@example.com";
    private static final String ASSESSOR = "evstest-assessor@example.com";
    private static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Value("${app.evidence.storage-dir}")
    String storageDir;

    private final ObjectMapper mapper = new ObjectMapper();
    private long controlId;

    @BeforeEach
    void setUp() {
        cleanUp();
        addUser(OFFICER, "SECURITY_OFFICER");
        addUser(ASSESSOR, "INTERNAL_ASSESSOR");
        controlId = jdbc.queryForObject("insert into controls (code, name, category) " +
                "values ('EVSTEST-1', 'Evidence screen control', 'TECHNOLOGICAL') returning id", Long.class);
    }

    @AfterEach
    void cleanUp() {
        List<String> stored = jdbc.queryForList("select stored_name from evidence " +
                "where title like 'Evidence screen test %' and stored_name is not null", String.class);
        for (String name : stored) {
            try {
                Files.deleteIfExists(Path.of(storageDir, name));
            } catch (Exception ignored) {
                // Best effort: the directory is a temp directory.
            }
        }
        jdbc.update("delete from evidence where title like 'Evidence screen test %'");
        jdbc.update("delete from policies where title like 'Evidence screen test %'");
        jdbc.update("delete from controls where code like 'EVSTEST-%'");
        jdbc.update("delete from users where email like 'evstest-%@example.com'");
    }

    private void addUser(String email, String role) {
        jdbc.update("insert into users (email, full_name, role_id, status) " +
                "select ?, 'Evs Tester', id, 'ACTIVE' from roles where name = ? on conflict (email) do nothing",
                email, role);
    }

    private static RequestPostProcessor officer() {
        return user(OFFICER).roles("SECURITY_OFFICER");
    }

    private static RequestPostProcessor assessor() {
        return user(ASSESSOR).roles("INTERNAL_ASSESSOR");
    }

    private long insertEvidence(String title, String status, LocalDate validUntil) {
        return jdbc.queryForObject("insert into evidence (control_id, title, evidence_type, collected_on, " +
                "valid_until, submitted_by, review_status) " +
                "select ?, ?, 'REPORT', ?, ?, id, ? from users where email = ? returning id",
                Long.class, controlId, PREFIX + title, validUntil.minusYears(1), validUntil, status, OFFICER);
    }

    private String storedName(long id) {
        return jdbc.queryForObject("select stored_name from evidence where id = ?", String.class, id);
    }

    @Test
    void anonymousCannotListOrDownload() throws Exception {
        mvc.perform(get("/api/evidence")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/evidence/1/file")).andExpect(status().isUnauthorized());
    }

    @Test
    void officerSubmitsWithPolicyAndNotesAndSeesDetail() throws Exception {
        long policyId = jdbc.queryForObject("insert into policies (title, category, owner_id) " +
                "select ?, 'Access', id from users where email = ? returning id", Long.class,
                PREFIX + "Policy", OFFICER);
        String body = """
                {"controlId":%d,"title":"%sSubmitted","evidenceType":"REVIEW","collectedOn":"2026-01-01",
                 "validUntil":"2027-01-01","policyId":%d,"notes":"For the reviewer"}
                """.formatted(controlId, PREFIX, policyId);
        String json = mvc.perform(post("/api/evidence").with(officer())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(json).get("id").asLong();

        mvc.perform(get("/api/evidence/" + id).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.controlCode").value("EVSTEST-1"))
                .andExpect(jsonPath("$.policyTitle").value(PREFIX + "Policy"))
                .andExpect(jsonPath("$.notes").value("For the reviewer"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.mine").value(true));
        mvc.perform(get("/api/evidence/" + id).with(assessor()))
                .andExpect(jsonPath("$.mine").value(false));
    }

    @Test
    void unknownTypeOrPolicyIsRefused() throws Exception {
        String body = """
                {"controlId":%d,"title":"%sBad","evidenceType":"%s","collectedOn":"2026-01-01",
                 "validUntil":"2027-01-01","policyId":%s}
                """;
        mvc.perform(post("/api/evidence").with(officer()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(controlId, PREFIX, "SELFIE", "null")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/evidence").with(officer()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(controlId, PREFIX, "REPORT", "-1")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listShowsExpiryStatuses() throws Exception {
        LocalDate today = LocalDate.now();
        long valid = insertEvidence("Valid", "APPROVED", today.plusYears(1));
        long expiring = insertEvidence("Expiring", "APPROVED", today.plusDays(10));
        long expired = insertEvidence("Expired", "APPROVED", today.minusDays(1));
        long pending = insertEvidence("Pending", "SUBMITTED", today.minusDays(1));

        String json = mvc.perform(get("/api/evidence").with(assessor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var rows = mapper.readTree(json);
        java.util.Map<Long, String> statusById = new java.util.HashMap<>();
        rows.forEach(r -> statusById.put(r.get("id").asLong(), r.get("status").asText()));
        assertThat(statusById).containsEntry(valid, "APPROVED")
                .containsEntry(expiring, "EXPIRING")
                .containsEntry(expired, "EXPIRED")
                .containsEntry(pending, "SUBMITTED");
        rows.forEach(r -> {
            if (r.get("id").asLong() == valid) {
                assertThat(r.get("controlCode").asText()).isEqualTo("EVSTEST-1");
                assertThat(r.get("submittedBy").asText()).isEqualTo("Evs Tester");
            }
        });
    }

    @Test
    void unknownEvidenceIsNotFound() throws Exception {
        mvc.perform(get("/api/evidence/-1").with(officer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/evidence/-1/file").with(officer())).andExpect(status().isNotFound());
    }

    @Test
    void uploadIgnoresClientPathAndDownloadReturnsSameBytes() throws Exception {
        long id = insertEvidence("Upload", "SUBMITTED", LocalDate.now().plusYears(1));
        MockMultipartFile file = new MockMultipartFile("file", "../../evil.pdf", "text/html", PDF);

        mvc.perform(multipart("/api/evidence/" + id + "/file").file(file).with(officer()))
                .andExpect(status().isOk());

        String stored = storedName(id);
        assertThat(stored).matches("[0-9a-f-]{36}\\.pdf");
        assertThat(Path.of(storageDir, stored)).exists();
        mvc.perform(get("/api/evidence/" + id + "/file").with(assessor()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("evil.pdf")))
                .andExpect(content().bytes(PDF));
        mvc.perform(get("/api/evidence/" + id).with(officer()))
                .andExpect(jsonPath("$.fileName").value("evil.pdf"))
                .andExpect(jsonPath("$.fileSize").value(PDF.length));
    }

    @Test
    void disallowedTypeOrMismatchedContentIsRefused() throws Exception {
        long id = insertEvidence("Types", "SUBMITTED", LocalDate.now().plusYears(1));
        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "tool.exe", null, PDF)).with(officer()))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "fake.pdf", null, "MZ binary".getBytes())).with(officer()))
                .andExpect(status().isUnsupportedMediaType());
        assertThat(storedName(id)).isNull();
    }

    @Test
    void fileOverTheLimitIsRefused() throws Exception {
        long id = insertEvidence("Large", "SUBMITTED", LocalDate.now().plusYears(1));
        byte[] big = new byte[3 * 1024];
        System.arraycopy(PDF, 0, big, 0, PDF.length);
        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "big.pdf", null, big)).with(officer()))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void assessorCannotUpload() throws Exception {
        long id = insertEvidence("Role", "SUBMITTED", LocalDate.now().plusYears(1));
        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "a.pdf", null, PDF)).with(assessor()))
                .andExpect(status().isForbidden());
    }

    @Test
    void replacingFileDeletesOldOneAndResetsReview() throws Exception {
        long id = insertEvidence("Replace", "SUBMITTED", LocalDate.now().plusYears(1));
        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "first.pdf", null, PDF)).with(officer()))
                .andExpect(status().isOk());
        String first = storedName(id);

        mvc.perform(put("/api/evidence/" + id + "/review").with(assessor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"Looks good\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/evidence/" + id).with(officer()))
                .andExpect(jsonPath("$.reviewStatus").value("APPROVED"))
                .andExpect(jsonPath("$.reviewer").value("Evs Tester"))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty());

        mvc.perform(multipart("/api/evidence/" + id + "/file")
                        .file(new MockMultipartFile("file", "second.csv", null, "a,b\n1,2".getBytes())).with(officer()))
                .andExpect(status().isOk());
        assertThat(Path.of(storageDir, first)).doesNotExist();
        assertThat(Path.of(storageDir, storedName(id))).exists();
        mvc.perform(get("/api/evidence/" + id).with(officer()))
                .andExpect(jsonPath("$.reviewStatus").value("SUBMITTED"))
                .andExpect(jsonPath("$.fileName").value("second.csv"));
    }
}
