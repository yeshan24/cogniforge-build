package com.cogniforge.common;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PagingApiTest {

    @Autowired
    MockMvc mvc;

    private void createControl() throws Exception {
        mvc.perform(post("/api/controls").with(user("pager").roles("SECURITY_OFFICER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PG-%s\",\"name\":\"Paging control\",\"category\":\"TECHNOLOGICAL\"}"
                                .formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase())))
                .andExpect(status().isCreated());
    }

    private List<Integer> ids(String url) throws Exception {
        String json = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$[*].id");
    }

    @Test
    @WithMockUser(roles = "SECURITY_OFFICER")
    void controlsArePagedWithLimitAndOffset() throws Exception {
        createControl();
        createControl();
        createControl();

        List<Integer> all = ids("/api/controls");
        List<Integer> first = ids("/api/controls?limit=2");
        List<Integer> second = ids("/api/controls?limit=2&offset=2");

        assertThat(all.size()).isGreaterThanOrEqualTo(3).isLessThanOrEqualTo(Paging.MAX_LIMIT);
        assertThat(first).containsExactlyElementsOf(all.subList(0, 2));
        assertThat(second).containsExactlyElementsOf(all.subList(2, Math.min(4, all.size())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/controls", "/api/actions", "/api/evidence", "/api/policies",
            "/api/assessments", "/api/assessments/gaps"})
    @WithMockUser(roles = "SECURITY_OFFICER")
    void listEndpointsAcceptAndValidatePaging(String url) throws Exception {
        mvc.perform(get(url + "?limit=1&offset=0")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(1)));
        mvc.perform(get(url + "?limit=0")).andExpect(status().isBadRequest());
        mvc.perform(get(url + "?limit=" + (Paging.MAX_LIMIT + 1))).andExpect(status().isBadRequest());
        mvc.perform(get(url + "?offset=-1")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "IT_ADMINISTRATOR")
    void adminUserListIsPaged() throws Exception {
        mvc.perform(get("/api/admin/users?limit=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(1)));
        mvc.perform(get("/api/admin/users?limit=0")).andExpect(status().isBadRequest());
    }
}
