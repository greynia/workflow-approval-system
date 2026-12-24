package com.eva.workflow.approval.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LeaveRequestIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createRequestPersistsPendingLeaveRequestWithDeputyFirstFlow() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(post("/api/requests")
                        .cookie(tokenCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(
                                "SICK",
                                "2026-05-20T09:00:00",
                                "2026-05-22T18:00:00",
                                "Family trip",
                                6
                        )))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicantId").value(7))
                .andExpect(jsonPath("$.deputyId").value(6))
                .andExpect(jsonPath("$.durationMinutes").value(1440))
                .andExpect(jsonPath("$.currentStage").value("WAITING_DEPUTY"))
                .andExpect(jsonPath("$.approvalSteps.length()").value(2))
                .andExpect(jsonPath("$.approvalSteps[0].stepType").value("DEPUTY"))
                .andExpect(jsonPath("$.approvalSteps[0].approverId").value(6))
                .andExpect(jsonPath("$.approvalSteps[1].stepType").value("MANAGER"))
                .andExpect(jsonPath("$.approvalSteps[1].approverId").value(5));
    }

    @Test
    void createRequestGeneratesThreeStepsWhenDurationExceedsOneDayThreshold() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(post("/api/requests")
                        .cookie(tokenCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(
                                "SICK",
                                "2026-06-01T09:00:00",
                                "2026-06-05T18:00:00",
                                "Long trip",
                                6
                        )))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.durationMinutes").value(2400))
                .andExpect(jsonPath("$.approvalSteps.length()").value(3))
                .andExpect(jsonPath("$.approvalSteps[0].stepType").value("DEPUTY"))
                .andExpect(jsonPath("$.approvalSteps[1].stepType").value("MANAGER"))
                .andExpect(jsonPath("$.approvalSteps[2].stepType").value("MANAGER"))
                .andExpect(jsonPath("$.approvalSteps[2].approverId").value(2));
    }

    @Test
    void calculateReturnsDurationExcludingLunchAndWeekend() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(post("/api/requests/calculate")
                        .cookie(tokenCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "startTime": "2026-04-23T09:00:00",
                                  "endTime": "2026-04-27T18:00:00"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes").value(1440));
    }

    @Test
    void createRejectsDeputySameAsApplicant() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(post("/api/requests")
                        .cookie(tokenCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(
                                "SICK",
                                "2026-04-20T09:00:00",
                                "2026-04-20T18:00:00",
                                "One day off",
                                7
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void createRejectsDeputyWhenDeputyHasOverlappingLeave() throws Exception {
        Cookie deputyCookie = loginAndGetCookie("li.jianguo@example.com", "password123");
        Cookie applicantCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        createRequest(deputyCookie, requestBody(
                "SICK",
                "2026-06-10T09:00:00",
                "2026-06-12T18:00:00",
                "Deputy is away",
                8
        ));

        mockMvc.perform(post("/api/requests")
                        .cookie(applicantCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(
                                "SICK",
                                "2026-06-11T09:00:00",
                                "2026-06-12T18:00:00",
                                "Applicant leave",
                                6
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("Deputy is already on leave for the selected period"));
    }

    @Test
    void createRejectsApplicantWhenApplicantHasOverlappingLeave() throws Exception {
        Cookie applicantCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        createRequest(applicantCookie, requestBody(
                "SICK",
                "2026-06-15T09:00:00",
                "2026-06-17T18:00:00",
                "First leave",
                6
        ));

        mockMvc.perform(post("/api/requests")
                        .cookie(applicantCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(
                                "SICK",
                                "2026-06-16T09:00:00",
                                "2026-06-17T18:00:00",
                                "Overlapping leave",
                                6
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("Applicant is already on leave for the selected period"));
    }

    @Test
    void cancelPendingRequestMarksStatusCancelledAndSkipsPendingSteps() throws Exception {
        Cookie applicantCookie = loginAndGetCookie("huang.yating@example.com", "password123");
        // Only leave that has not started can be cancelled.
        LocalDate monday = LocalDate.now().plusYears(3).withMonth(7).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY));
        int quota = annualQuota(applicantCookie, monday.getYear());
        assertAnnualBalance(applicantCookie, monday.getYear(), quota, 0);

        Long requestId = createRequest(applicantCookie, requestBody(
                "ANNUAL",
                monday + "T09:00:00",
                monday + "T18:00:00",
                "Cancelable",
                6
        ));

        assertAnnualBalance(applicantCookie, monday.getYear(), quota, 480);

        mockMvc.perform(patch("/api/requests/{id}/cancel", requestId)
                        .cookie(applicantCookie))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/requests/{id}", requestId)
                        .cookie(applicantCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.approvalSteps[*].status", hasItem("SKIPPED")));

        assertAnnualBalance(applicantCookie, monday.getYear(), quota, 0);
    }

    @Test
    void aiReviewCompletesAndReturnsHardRuleFlagsForCreatedRequest() throws Exception {
        Cookie applicantCookie = loginAndGetCookie("zhou.yijun@example.com", "password123");
        Cookie managerCookie = loginAndGetCookie("zhang.meiling@example.com", "password123");

        Long requestId = createRequest(applicantCookie, requestBody(
                "PERSONAL",
                "2026-09-01T09:00:00",
                "2026-09-01T18:00:00",
                "New hire short leave integration test",
                7
        ), "zh-TW");

        String response = awaitCompletedAiReview(managerCookie, requestId);

        assertThat(JsonPath.<String>read(response, "$.status")).isEqualTo("COMPLETED");
        assertThat(JsonPath.<String>read(response, "$.riskLevel")).isEqualTo("MEDIUM");
        assertThat(JsonPath.<String>read(response, "$.provider")).isEqualTo("LOCAL");
        assertThat(JsonPath.<String>read(response, "$.hardRuleFlags[0].code")).isEqualTo("NEW_HIRE_SHORT_LEAVE");
        assertThat(JsonPath.<String>read(response, "$.hardRuleFlags[0].level")).isEqualTo("MEDIUM");
        assertThat(JsonPath.<String>read(response, "$.riskReasons[0]")).isEqualTo("新進員工在到職 90 天內申請請假");
    }

    @Test
    void listRejectsInvalidPaginationArguments() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(get("/api/requests")
                        .cookie(tokenCookie)
                        .param("page", "-1")
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private String requestBody(String type, String startTime, String endTime, String reason, int deputyId) {
        return """
                {
                  "type": "%s",
                  "startTime": "%s",
                  "endTime": "%s",
                  "reason": "%s",
                  "deputyId": %d
                }
                """.formatted(type, startTime, endTime, reason, deputyId);
    }

    private Long createRequest(Cookie tokenCookie, String body) throws Exception {
        return createRequest(tokenCookie, body, null);
    }

    private Long createRequest(Cookie tokenCookie, String body, String acceptLanguage) throws Exception {
        var requestBuilder = post("/api/requests")
                .cookie(tokenCookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (acceptLanguage != null) {
            requestBuilder.header("Accept-Language", acceptLanguage);
        }

        MvcResult result = mockMvc.perform(requestBuilder)
                .andExpect(status().isCreated())
                .andReturn();

        Number requestId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return requestId.longValue();
    }

    private void assertAnnualBalance(Cookie tokenCookie, int year, int quotaMinutes, int usedMinutes) throws Exception {
        mockMvc.perform(get("/api/requests/balance")
                        .cookie(tokenCookie)
                        .param("year", String.valueOf(year)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.leaveType == 'ANNUAL')].quotaMinutes").value(hasItem(quotaMinutes)))
                .andExpect(jsonPath("$[?(@.leaveType == 'ANNUAL')].usedMinutes").value(hasItem(usedMinutes)))
                .andExpect(jsonPath("$[?(@.leaveType == 'ANNUAL')].remainingMinutes").value(hasItem(quotaMinutes - usedMinutes)));
    }

    // The quota grows with seniority, so it depends on the year the tests run in.
    private int annualQuota(Cookie tokenCookie, int year) throws Exception {
        String balances = mockMvc.perform(get("/api/requests/balance")
                        .cookie(tokenCookie)
                        .param("year", String.valueOf(year)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<List<Integer>>read(balances, "$[?(@.leaveType == 'ANNUAL')].quotaMinutes").get(0);
    }

    private Cookie loginAndGetCookie(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();

        return result.getResponse().getCookie("workflow-token");
    }

    private String awaitCompletedAiReview(Cookie tokenCookie, Long requestId) throws Exception {
        String lastResponse = "";
        int lastStatus = 0;

        for (int i = 0; i < 20; i++) {
            MvcResult result = mockMvc.perform(get("/api/requests/{id}/ai-review", requestId)
                            .cookie(tokenCookie))
                    .andReturn();
            lastStatus = result.getResponse().getStatus();
            lastResponse = result.getResponse().getContentAsString();

            if (lastStatus == 200 && "COMPLETED".equals(JsonPath.read(lastResponse, "$.status"))) {
                return lastResponse;
            }

            Thread.sleep(250);
        }

        assertThat(lastStatus).isEqualTo(200);
        assertThat(lastResponse).contains("\"COMPLETED\"");
        return lastResponse;
    }
}
