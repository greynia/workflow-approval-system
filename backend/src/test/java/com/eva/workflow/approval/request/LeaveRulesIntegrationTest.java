package com.eva.workflow.approval.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.eva.workflow.approval.application.approval.WorkflowRuleAssembler;
import com.eva.workflow.approval.common.enums.ApprovalStepType;
import com.eva.workflow.approval.common.enums.StepStatus;
import com.eva.workflow.approval.domain.approval.model.ApprovalRule;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.ApprovalStepEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.ApprovalStepRepository;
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

    @Autowired
    private ApprovalStepRepository approvalStepRepository;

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
    void crossYearLeaveIsChargedToTheYearEachDayFallsIn() throws Exception {
        Cookie employee = login("li.jianguo@example.com", "password123");
        int usedBefore2026 = usedSickMinutes(employee, 2026);
        int usedBefore2027 = usedSickMinutes(employee, 2027);

        Long requestId = createLeave(employee, "2026-12-30T09:00:00", "2027-01-05T18:00:00", 8);
        int duration = JsonPath.read(getDetail(employee, requestId), "$.durationMinutes");

        assertThat(usedSickMinutes(employee, 2026) - usedBefore2026).isEqualTo(2 * 480);
        assertThat(usedSickMinutes(employee, 2027) - usedBefore2027).isEqualTo(duration - 2 * 480).isPositive();

        mockMvc.perform(patch("/api/requests/{id}/cancel", requestId).cookie(employee))
                .andExpect(status().isNoContent());

        assertThat(usedSickMinutes(employee, 2026)).isEqualTo(usedBefore2026);
        assertThat(usedSickMinutes(employee, 2027)).isEqualTo(usedBefore2027);
    }

    @Test
    void concurrentRequestsNeverLoseABalanceDeduction() throws Exception {
        Cookie employee = login("wu.junxian@example.com", "password123");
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

    @Test
    void recallingALeaveInProgressRefundsOnlyTheRestAndOnlyAfterApproval() throws Exception {
        Cookie employee = login("zhang.meiling@example.com", "password123");
        Cookie deputy = login("wu.junxian@example.com", "password123");
        Cookie manager = login("chen.daming@example.com", "password123");
        Cookie boss = login("admin@example.com", "password123");

        // From Monday of last week to Friday of next week, so "now" is always in the middle.
        LocalDate monday = LocalDate.now(TAIPEI).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDateTime start = monday.minusWeeks(1).atTime(9, 0);
        LocalDateTime end = monday.plusWeeks(1).plusDays(4).atTime(18, 0);
        int usedBefore = usedSickMinutes(employee, start.getYear(), end.getYear());

        Long requestId = createLeave(employee, start.toString(), end.toString(), 8);
        approvePendingStep(deputy, requestId);
        approvePendingStep(manager, requestId);
        approvePendingStep(boss, requestId);
        int originalDuration = JsonPath.read(getDetail(employee, requestId), "$.durationMinutes");

        requestRecall(employee, requestId);

        String awaitingApproval = getDetail(employee, requestId);
        assertThat(JsonPath.<String>read(awaitingApproval, "$.status")).isEqualTo("PENDING_RECALL");
        assertThat((Integer) JsonPath.read(awaitingApproval, "$.durationMinutes")).isEqualTo(originalDuration);
        assertThat(usedSickMinutes(employee, start.getYear(), end.getYear()) - usedBefore).isEqualTo(originalDuration);

        mockMvc.perform(post("/api/recalls/{stepId}/approve", pendingRecallStepId(manager, requestId)).cookie(manager))
                .andExpect(status().isNoContent());

        String recalled = getDetail(employee, requestId);
        int takenMinutes = JsonPath.read(recalled, "$.durationMinutes");
        assertThat(JsonPath.<String>read(recalled, "$.status")).isEqualTo("APPROVED");
        assertThat(takenMinutes).isBetween(5 * 480, 10 * 480);
        assertThat(LocalDateTime.parse(JsonPath.read(recalled, "$.endTime"))).isBefore(end);
        assertThat(usedSickMinutes(employee, start.getYear(), end.getYear()) - usedBefore).isEqualTo(takenMinutes);
    }

    @Test
    void recallStepCannotBeDecidedThroughTheOrdinaryApprovalEndpoint() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        Cookie deputy = login("li.jianguo@example.com", "password123");
        Cookie manager = login("zhang.meiling@example.com", "password123");
        LocalDate day = LocalDate.now(TAIPEI).plusDays(60).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));

        Long requestId = createLeave(employee, day.atTime(9, 0).toString(), day.atTime(18, 0).toString(), 6);
        approvePendingStep(deputy, requestId);
        approvePendingStep(manager, requestId);
        requestRecall(employee, requestId);
        Long recallStepId = pendingRecallStepId(manager, requestId);

        for (String decision : List.of("approve", "reject")) {
            mockMvc.perform(post("/api/approvals/{stepId}/" + decision, recallStepId)
                            .cookie(manager)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"comment\": \"wrong endpoint\"}"))
                    .andExpect(status().isBadRequest());
        }

        assertThat(JsonPath.<String>read(getDetail(employee, requestId), "$.status")).isEqualTo("PENDING_RECALL");
    }

    @Test
    void simultaneousSubmissionsCannotBookTheSameDayTwice() throws Exception {
        Cookie employee = login("zhou.yijun@example.com", "password123");
        LocalDate day = futureMonday(26);

        List<Integer> statuses = inParallel(IntStream.range(0, 4)
                .mapToObj(i -> (Callable<Integer>) () ->
                        create(employee, "SICK", day.atTime(9, 0), day.atTime(18, 0), "double click", 7)
                                .andReturn().getResponse().getStatus())
                .toList());

        assertThat(statuses).containsExactlyInAnyOrder(201, 400, 400, 400);
    }

    @Test
    void leaveWaitingForARecallDecisionStillOccupiesItsDays() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        Cookie manager = login("zhang.meiling@example.com", "password123");
        LocalDate day = futureMonday(34);
        Long requestId = createLeave(employee, day.atTime(9, 0).toString(), day.atTime(18, 0).toString(), 6);
        approvePendingStep(login("li.jianguo@example.com", "password123"), requestId);
        approvePendingStep(manager, requestId);
        requestRecall(employee, requestId);

        // If the manager rejects the recall, the first leave is approved again.
        create(employee, "SICK", day.atTime(9, 0), day.atTime(18, 0), "same day again", 6)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Applicant is already on leave for the selected period"));

        List<ApprovalStepEntity> pendingRecalls = approvalStepRepository.findByApproverIdAndStepTypeAndStatus(
                5L, ApprovalStepType.RECALL, StepStatus.PENDING);
        assertThat(pendingRecalls).isNotEmpty()
                .allMatch(step -> Hibernate.isInitialized(step.getLeaveRequest().getMinutesByYear()), "loads the minutes in one query")
                .doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "2101", "999999999"})
    void balanceIsOnlyAvailableForPlausibleYears(String year) throws Exception {
        mockMvc.perform(get("/api/requests/balance")
                        .cookie(login("huang.yating@example.com", "password123"))
                        .param("year", year))
                .andExpect(status().isBadRequest());
    }

    private LocalDate futureMonday(int weeksAhead) {
        return LocalDate.now(TAIPEI).plusWeeks(weeksAhead).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
    }

    private ResultActions create(
            Cookie cookie, String type, LocalDateTime startTime, LocalDateTime endTime, String reason, int deputyId
    ) throws Exception {
        return mockMvc.perform(post("/api/requests")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"type": "%s", "startTime": "%s", "endTime": "%s", "reason": %s, "deputyId": %d}
                        """.formatted(type, startTime, endTime, reason == null ? null : '"' + reason + '"', deputyId)));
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
