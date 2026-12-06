package com.cogniforge.controls;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Every framework made here has a code starting TST_ and is removed after each test.
@SpringBootTest
@AutoConfigureMockMvc
class CustomFrameworkApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void removeTestFrameworks() {
        jdbc.update("delete from requirements where framework_id in (select id from frameworks where code like 'TST\\_%')");
        jdbc.update("delete from framework_sections where framework_id in (select id from frameworks where code like 'TST\\_%')");
        jdbc.update("delete from frameworks where code like 'TST\\_%'");
    }

    private static String newCode() {
        return "TST_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private ResultActions postJson(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String createFramework() throws Exception {
        String code = newCode();
        postJson("/api/frameworks", "{\"code\":\"" + code + "\",\"name\":\"Test framework\",\"version\":\"1.0\"," +
                "\"description\":\"For tests\"}").andExpect(status().isCreated());
        return code;
    }

    private ResultActions importCsv(String code, String csv) throws Exception {
        return importBytes(code, csv.getBytes(StandardCharsets.UTF_8));
    }

    private ResultActions importBytes(String code, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/frameworks/" + code + "/requirements/import")
                .file(new MockMultipartFile("file", "reqs.csv", "text/csv", bytes)));
    }

    private int requirementCount(String code) {
        return jdbc.queryForObject("select count(*) from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = ?", Integer.class, code);
    }

    // ---- Access ----

    @Test
    void anonymousCannotCreate() throws Exception {
        postJson("/api/frameworks", "{\"code\":\"TST_X\",\"name\":\"x\",\"version\":\"1\"}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void nonWriterCannotCreate() throws Exception {
        postJson("/api/frameworks", "{\"code\":\"TST_X\",\"name\":\"x\",\"version\":\"1\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EXECUTIVE_REVIEWER")
    void nonWriterCannotImport() throws Exception {
        importCsv("ISO27001", "id,title\nX.1,Thing\n").andExpect(status().isForbidden());
    }

    // ---- Create, edit, archive ----

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void createEditAndArchiveCustomFramework() throws Exception {
        String code = createFramework();
        mvc.perform(get("/api/frameworks/" + code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custom").value(true))
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.clauseCount").value(0));

        mvc.perform(put("/api/frameworks/" + code).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\",\"version\":\"2.0\",\"description\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.version").value("2.0"))
                .andExpect(jsonPath("$.description").doesNotExist());

        mvc.perform(post("/api/frameworks/" + code + "/archive")).andExpect(status().isNoContent());
        mvc.perform(get("/api/frameworks"))
                .andExpect(jsonPath("$[?(@.code == '" + code + "')]").isEmpty());
        mvc.perform(get("/api/frameworks?includeArchived=true"))
                .andExpect(jsonPath("$[?(@.code == '" + code + "')].archived").value(true));

        // Archived frameworks are frozen.
        postJson("/api/frameworks/" + code + "/requirements", "{\"clauseRef\":\"R1\",\"title\":\"x\"}")
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_ASSESSOR")
    void createRejectsBadOrDuplicateCode() throws Exception {
        postJson("/api/frameworks", "{\"code\":\"bad code!\",\"name\":\"x\",\"version\":\"1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Code must be")));
        postJson("/api/frameworks", "{\"code\":\"" + newCode() + "\",\"name\":\"\",\"version\":\"1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name is required."));
        postJson("/api/frameworks", "{\"code\":\"ISO27001\",\"name\":\"x\",\"version\":\"1\"}")
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void addRequirementsOneAtATime() throws Exception {
        String code = createFramework();
        postJson("/api/frameworks/" + code + "/requirements",
                "{\"clauseRef\":\"AC-1\",\"title\":\"Access policy\",\"domain\":\"Access control\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.domainName").value("Access control"));
        postJson("/api/frameworks/" + code + "/requirements", "{\"clauseRef\":\"ac-1\",\"title\":\"Again\"}")
                .andExpect(status().isConflict());
        postJson("/api/frameworks/" + code + "/requirements", "{\"clauseRef\":\"AC-2\",\"title\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title is required."));
        assertThat(requirementCount(code)).isEqualTo(1);
    }

    // ---- Built-in frameworks are read-only ----

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void builtInFrameworksCannotBeChanged() throws Exception {
        for (String code : new String[]{"ISO27001", "NIST_CSF"}) {
            int before = requirementCount(code);
            mvc.perform(put("/api/frameworks/" + code).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"x\",\"version\":\"9\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Built-in frameworks cannot be changed."));
            mvc.perform(post("/api/frameworks/" + code + "/archive")).andExpect(status().isForbidden());
            postJson("/api/frameworks/" + code + "/requirements", "{\"clauseRef\":\"ZZ-1\",\"title\":\"x\"}")
                    .andExpect(status().isForbidden());
            importCsv(code, "id,title\nZZ-2,x\n").andExpect(status().isForbidden());
            assertThat(requirementCount(code)).isEqualTo(before);
        }
        assertThat(jdbc.queryForObject("select count(*) from frameworks where code in ('ISO27001','NIST_CSF') " +
                "and (archived_at is not null or updated_at is not null)", Integer.class)).isZero();
    }

    // ---- CSV import ----

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void importsValidCsvWithQuotesAndOptionalColumns() throws Exception {
        String code = createFramework();
        String csv = "﻿ID,Title,Description,Domain\r\n" +
                "R-1,\"Keep an asset register, reviewed yearly\",,Assets\r\n" +
                "R-2,\"Use \"\"strong\"\" passwords\",\"Line one\nline two\",Access\r\n" +
                "\r\n" +
                "R-10,Back up data,,Operations\r\n";
        importCsv(code, csv).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(3));
        mvc.perform(get("/api/frameworks/" + code + "/requirements"))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].clauseRef").value("R-1"))
                .andExpect(jsonPath("$[0].title").value("Keep an asset register, reviewed yearly"))
                .andExpect(jsonPath("$[1].title").value("Use \"strong\" passwords"))
                .andExpect(jsonPath("$[1].description").value("Line one\nline two"))
                .andExpect(jsonPath("$[2].clauseRef").value("R-10"));
        mvc.perform(get("/api/requirements?framework=" + code))
                .andExpect(jsonPath("$[0].domainName").value("Assets"));
    }

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void rejectsDuplicateIdsInFileAndAgainstExisting() throws Exception {
        String code = createFramework();
        importCsv(code, "id,title\nA,One\nB,Two\na,Three\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Line 4: id a repeats line 2.")));
        assertThat(requirementCount(code)).isZero();

        importCsv(code, "id,title\nA,One\n").andExpect(status().isOk());
        importCsv(code, "id,title\nB,Two\nA,Again\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Line 3: id A already exists")));
        assertThat(requirementCount(code)).isEqualTo(1);
    }

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void rejectsBadHeaders() throws Exception {
        String code = createFramework();
        importCsv(code, "id,name\nA,x\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("unknown column \"name\"")));
        importCsv(code, "id,description\nA,x\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("must include an \"title\"")));
        importCsv(code, "id,title,id\nA,x,B\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("column \"id\" appears twice")));
        importCsv(code, "id,title\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file has a header but no requirements."));
        importCsv(code, "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file is empty."));
    }

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void rejectsMalformedRowsAndLongValuesWithoutImportingAnything() throws Exception {
        String code = createFramework();
        importCsv(code, "id,title\nA,ok\nB\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Line 3: expected 2 columns but found 1.")));
        importCsv(code, "id,title\nA,\"not closed\n").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("quoted field is not closed")));
        importCsv(code, "id,title\nA,\"x\"y\n").andExpect(status().isBadRequest());
        importCsv(code, "id,title\n" + "X".repeat(31) + ",ok\nB," + "t".repeat(256) + "\nC d,ok\nD,\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Line 2: id is longer than 30 characters.")))
                .andExpect(jsonPath("$.message").value(containsString("Line 3: title is longer than 255 characters.")))
                .andExpect(jsonPath("$.message").value(containsString("Line 4: id may only use")))
                .andExpect(jsonPath("$.message").value(containsString("Line 5: title is required.")));
        assertThat(requirementCount(code)).isZero();
    }

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void rejectsOversizedTooManyRowsAndBinaryFiles() throws Exception {
        String code = createFramework();
        importBytes(code, new byte[FrameworkService.MAX_CSV_BYTES + 1]).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file is larger than 256 KB."));

        StringBuilder many = new StringBuilder("id,title\n");
        for (int i = 0; i <= FrameworkService.MAX_CSV_ROWS; i++) many.append("R").append(i).append(",t\n");
        importCsv(code, many.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("more than 1000 requirements")));

        importBytes(code, new byte[]{(byte) 0xC3, 0x28, 0x2C}).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file is not UTF-8 text."));
        assertThat(requirementCount(code)).isZero();
    }

    @Test
    @WithMockUser(roles = "SECURITY_MANAGER")
    void unknownFrameworkIsNotFound() throws Exception {
        importCsv("TST_NOPE", "id,title\nA,x\n").andExpect(status().isNotFound());
    }
}
