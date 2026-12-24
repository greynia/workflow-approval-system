package com.eva.workflow.approval.api;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.eva.workflow.approval.TestcontainersConfiguration;

import jakarta.servlet.http.Cookie;

/** A request the caller got wrong must be answered with a 4xx, not reported as a server error. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ClientErrorIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource({
            "/api/admin/audit-logs?createdFrom=2026-01-01T00:00, createdFrom",
            "/api/admin/leave-balances?year=soon, year",
            "/api/requests/abc, id",
    })
    void valueOfTheWrongTypeIsABadRequestNamingTheParameter(String url, String parameter) throws Exception {
        mockMvc.perform(get(url).cookie(adminCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value(containsString("'" + parameter + "'")));
    }

    @ParameterizedTest
    @CsvSource({
            "/api/requests?page=-1",
            "/api/admin/audit-logs?size=1000",
    })
    void valueOutOfRangeIsABadRequest(String url) throws Exception {
        mockMvc.perform(get(url).cookie(adminCookie()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownPathIsNotFound() throws Exception {
        mockMvc.perform(get("/api/no-such-endpoint").cookie(adminCookie()))
                .andExpect(status().isNotFound());
    }

    @Test
    void unsupportedContentTypeIsReportedAsSuch() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType());
    }

    private Cookie adminCookie() throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@example.com", "password": "password123"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("workflow-token");
    }
}
