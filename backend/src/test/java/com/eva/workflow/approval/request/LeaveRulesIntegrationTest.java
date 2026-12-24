package com.eva.workflow.approval.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.eva.workflow.approval.application.approval.WorkflowRuleAssembler;
import com.eva.workflow.approval.domain.approval.model.ApprovalRule;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

/** Leave rules that only show up with the real workflow rules, real balances and real transactions. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LeaveRulesIntegrationTest {

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkflowRuleAssembler workflowRuleAssembler;

    @Test
    void everyBookableDurationMatchesAWorkflowRule() {
        List<ApprovalRule> rules = workflowRuleAssembler.loadActiveWorkflowRules();

        List<Integer> unmatched = IntStream.rangeClosed(1, 30 * 16)
                .map(halfHours -> halfHours * 30)
                .filter(minutes -> rules.stream().noneMatch(rule -> rule.matches(minutes)))
                .boxed()
                .toList();

        assertThat(unmatched).isEmpty();
    }

    @Test
    void leaveBetweenThreeAndFourDaysNeedsOnlyTheDirectManager() throws Exception {
        Cookie employee = login("zhou.yijun@example.com", "password123");

        Long requestId = createLeave(employee, "2026-11-09T09:00:00", "2026-11-12T13:00:00", 6);

        String detail = getDetail(employee, requestId);
        assertThat((Integer) JsonPath.read(detail, "$.durationMinutes")).isEqualTo(1620);
        assertThat(JsonPath.<List<Integer>>read(detail, "$.approvalSteps[*].approverId")).containsExactly(6, 5);
    }

    @Test
    void concurrentRequestsNeverLoseABalanceDeduction() throws Exception {
        Cookie employee = login("wu.junxian@example.com", "SalesRep123!");
        int usedBefore = usedSickMinutes(employee, 2026);

        List<Integer> statuses = inParallel(IntStream.rangeClosed(2, 5)
                .mapToObj(day -> (Callable<Integer>) () -> mockMvc.perform(post("/api/requests")
                                .cookie(employee)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(leaveBody("2026-11-0%dT09:00:00".formatted(day), "2026-11-0%dT18:00:00".formatted(day), 6)))
                        .andReturn().getResponse().getStatus())
                .toList());

        assertThat(statuses).contains(201).allMatch(status -> status == 201 || status == 409);
        long created = statuses.stream().filter(status -> status == 201).count();
        assertThat(usedSickMinutes(employee, 2026) - usedBefore).isEqualTo((int) created * 480);
    }

    @Test
    void firstBalanceLookupOfAYearSurvivesConcurrentRequests() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");

        List<Integer> statuses = inParallel(IntStream.range(0, 6)
                .mapToObj(i -> (Callable<Integer>) () -> mockMvc.perform(get("/api/requests/balance")
                                .cookie(employee)
                                .param("year", "2031"))
                        .andReturn().getResponse().getStatus())
                .toList());

        assertThat(statuses).containsOnly(200);
    }

    private <T> List<T> inParallel(List<Callable<T>> calls) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(calls.size());
        try {
            List<T> results = new ArrayList<>();
            for (Future<T> future : executor.invokeAll(calls)) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private Long createLeave(Cookie cookie, String startTime, String endTime, int deputyId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/requests")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(leaveBody(startTime, endTime, deputyId)))
                .andExpect(status().isCreated())
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
    }

    private String leaveBody(String startTime, String endTime, int deputyId) {
        return """
                {
                  "type": "SICK",
                  "startTime": "%s",
                  "endTime": "%s",
                  "reason": "leave rules test",
                  "deputyId": %d
                }
                """.formatted(startTime, endTime, deputyId);
    }

    private String getDetail(Cookie cookie, Long requestId) throws Exception {
        return mockMvc.perform(get("/api/requests/{id}", requestId).cookie(cookie))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void requestRecall(Cookie cookie, Long requestId) throws Exception {
        mockMvc.perform(patch("/api/requests/{id}/recall", requestId)
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"needed back at work\"}"))
                .andExpect(status().isNoContent());
    }

    private void approvePendingStep(Cookie cookie, Long requestId) throws Exception {
        mockMvc.perform(post("/api/approvals/{stepId}/approve", findStepId(cookie, "/api/approvals/pending", requestId))
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNoContent());
    }

    private Long pendingRecallStepId(Cookie cookie, Long requestId) throws Exception {
        return findStepId(cookie, "/api/recalls/pending", requestId);
    }

    private Long findStepId(Cookie cookie, String url, Long requestId) throws Exception {
        String body = mockMvc.perform(get(url).cookie(cookie))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<List<Map<String, Object>>>read(body, "$").stream()
                .filter(item -> requestId.longValue() == ((Number) item.get("requestId")).longValue())
                .map(item -> ((Number) item.get("stepId")).longValue())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No pending step for request " + requestId + " in " + url));
    }

    private int usedSickMinutes(Cookie cookie, int... years) throws Exception {
        int used = 0;
        for (int year : IntStream.of(years).distinct().toArray()) {
            String body = mockMvc.perform(get("/api/requests/balance").cookie(cookie).param("year", String.valueOf(year)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            used += JsonPath.<List<Integer>>read(body, "$[?(@.leaveType == 'SICK')].usedMinutes").get(0);
        }
        return used;
    }

    private Cookie login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("workflow-token");
    }
}
