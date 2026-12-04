package com.cogniforge.dashboard;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ReadinessApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    void anonymousRequestToReadinessIsRefused() throws Exception {
        mvc.perform(get("/api/dashboard/readiness/ISO27001")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void signedInUserGetsReadinessForSeededFramework() throws Exception {
        mvc.perform(get("/api/dashboard/readiness/ISO27001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.framework").value("ISO27001"))
                .andExpect(jsonPath("$.score").isNumber())
                .andExpect(jsonPath("$.requiredControls").isNumber());
    }

    @Test
    @WithMockUser(roles = "COMPLIANCE_OFFICER")
    void unknownFrameworkIsNotFound() throws Exception {
        mvc.perform(get("/api/dashboard/readiness/NOPE")).andExpect(status().isNotFound());
    }
}
