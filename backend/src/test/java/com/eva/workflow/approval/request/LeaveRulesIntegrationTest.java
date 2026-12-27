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
import java.time.temporal.Temporal;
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
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.EmployeeRepository;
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

    @Autowired
    private EmployeeRepository employeeRepository;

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
        int firstYear = LocalDate.now(TAIPEI).getYear() + 1;
        LocalDate start = LocalDate.of(firstYear, 12, 25);
        LocalDate end = LocalDate.of(firstYear + 1, 1, 7);
        int usedBeforeFirstYear = usedSickMinutes(employee, firstYear);
        int usedBeforeSecondYear = usedSickMinutes(employee, firstYear + 1);

        Long requestId = createLeave(employee, start.atTime(9, 0).toString(), end.atTime(18, 0).toString(), 8);

        assertThat(usedSickMinutes(employee, firstYear) - usedBeforeFirstYear)
                .isEqualTo(480 * weekdays(start, LocalDate.of(firstYear, 12, 31)));
        assertThat(usedSickMinutes(employee, firstYear + 1) - usedBeforeSecondYear)
                .isEqualTo(480 * weekdays(LocalDate.of(firstYear + 1, 1, 1), end));

        mockMvc.perform(patch("/api/requests/{id}/cancel", requestId).cookie(employee))
                .andExpect(status().isNoContent());

        assertThat(usedSickMinutes(employee, firstYear)).isEqualTo(usedBeforeFirstYear);
        assertThat(usedSickMinutes(employee, firstYear + 1)).isEqualTo(usedBeforeSecondYear);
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

        // The longest leave allowed, with "now" in the middle: at least 4 working days on either side.
        LocalDateTime start = LocalDate.now(TAIPEI).minusDays(6).atTime(9, 0);
        LocalDateTime end = LocalDate.now(TAIPEI).plusDays(7).atTime(18, 0);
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
        assertThat(takenMinutes).isBetween(4 * 480, 5 * 480);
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
    void aSingleLeaveLastsAtMostFourteenCalendarDays() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        LocalDate start = futureMonday(20);

        calculate(employee, start.atTime(9, 0), start.plusDays(13).atTime(18, 0)).andExpect(status().isOk());
        calculate(employee, start.atTime(9, 0), start.plusDays(14).atTime(18, 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A single leave can last at most 14 calendar days, weekends included"));
        create(employee, "SICK", start.atTime(9, 0), start.plusDays(14).atTime(18, 0), "too long", 6)
                .andExpect(status().isBadRequest());
        // Used to walk through every one of the 2.9 million days.
        calculate(employee, LocalDateTime.of(2000, 1, 1, 9, 0), LocalDateTime.of(9999, 1, 1, 18, 0))
                .andExpect(status().isBadRequest());
    }

    @Test
    void annualLeaveIsAtLeastHalfADay() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        LocalDate day = futureMonday(22);

        create(employee, "ANNUAL", day.atTime(9, 0), day.atTime(12, 30), "short", 6)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Annual leave must be at least half a day (4 hours)"));
        create(employee, "ANNUAL", day.atTime(9, 0), day.atTime(14, 0), "half a day", 6)
                .andExpect(status().isCreated());
    }

    @Test
    void leaveBeyondTheRemainingQuotaIsRefusedWithTheReason() throws Exception {
        Cookie employee = login("li.jianguo@example.com", "password123");
        // The quota is 14 days. A year far ahead, so that no other test uses it.
        LocalDate first = LocalDate.of(2040, 3, 5);
        LocalDate second = first.plusWeeks(4);
        create(employee, "PERSONAL", first.atTime(9, 0), first.plusDays(11).atTime(18, 0), "trip", 8)
                .andExpect(status().isCreated());

        create(employee, "PERSONAL", second.atTime(9, 0), second.plusDays(11).atTime(18, 0), "trip", 8)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("There is not enough leave left for this request"));
        mockMvc.perform(post("/api/requests")
                        .cookie(employee)
                        .header("Accept-Language", "zh-TW")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type": "PERSONAL", "startTime": "%s", "endTime": "%s", "reason": "trip", "deputyId": 8}
                                """.formatted(second.atTime(9, 0), second.plusDays(11).atTime(18, 0))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("假期餘額不足，無法送出申請"));
    }

    @Test
    void lateLeaveIsRefusedUnlessItIsSickLeaveOrExplained() throws Exception {
        Cookie employee = login("wang.zhiwei@example.com", "password123");
        LocalDate day = LocalDate.now(TAIPEI).plusDays(1).with(this::sameOrNextWeekday);

        create(employee, "ANNUAL", day.atTime(9, 0), day.atTime(18, 0), "trip", 8)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Annual leave must be requested 3 working days ahead, or 10 working days ahead for 4 days or more"));
        create(employee, "PERSONAL", day.atTime(9, 0), day.atTime(10, 0), "  ", 8)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A reason is required for leave that was not requested in advance"));
        create(employee, "PERSONAL", day.atTime(9, 0), day.atTime(10, 0), "burst pipe at home", 8)
                .andExpect(status().isCreated());
        create(employee, "SICK", day.atTime(10, 0), day.atTime(11, 0), null, 8)
                .andExpect(status().isCreated());
    }

    @Test
    void pendingLeaveCannotBeCancelledOnceItHasStarted() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        LocalDate day = LocalDate.now(TAIPEI).minusDays(7).with(this::sameOrNextWeekday);
        Long requestId = createLeave(employee, day.atTime(9, 0).toString(), day.atTime(18, 0).toString(), 9);
        int used = usedSickMinutes(employee, day.getYear());

        mockMvc.perform(patch("/api/requests/{id}/cancel", requestId).cookie(employee))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Leave that has already started cannot be cancelled. Please ask your manager to reject it"));

        assertThat(JsonPath.<String>read(getDetail(employee, requestId), "$.status")).isEqualTo("PENDING");
        assertThat(usedSickMinutes(employee, day.getYear())).isEqualTo(used);
    }

    @Test
    void deputyCanOnlyTakeSickLeaveWhileCoveringForSomeone() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        Cookie deputy = login("li.jianguo@example.com", "password123");
        LocalDate day = futureMonday(24);
        Long covered = createLeave(employee, day.atTime(9, 0).toString(), day.plusDays(1).atTime(18, 0).toString(), 6);

        for (String type : List.of("ANNUAL", "PERSONAL", "OTHER")) {
            create(deputy, type, day.plusDays(1).atTime(9, 0), day.plusDays(2).atTime(18, 0), "also away", 8)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(
                            "You are covering for a colleague during the selected period, so only sick leave can be requested"));
        }
        create(deputy, "SICK", day.atTime(9, 0), day.atTime(18, 0), "flu", 8)
                .andExpect(status().isCreated());
        create(deputy, "PERSONAL", day.plusDays(2).atTime(9, 0), day.plusDays(2).atTime(18, 0), "the day after", 8)
                .andExpect(status().isCreated());

        mockMvc.perform(patch("/api/requests/{id}/cancel", covered).cookie(employee)).andExpect(status().isNoContent());
        create(deputy, "PERSONAL", day.plusDays(1).atTime(9, 0), day.plusDays(1).atTime(18, 0), "no longer covering", 8)
                .andExpect(status().isCreated());
    }

    @Test
    void serviceAccountsCannotCoverForSomeone() throws Exception {
        Cookie employee = login("huang.yating@example.com", "password123");
        int serviceAccountId = employeeRepository.findByEmail("ai-agent@system.local").orElseThrow().getId().intValue();
        LocalDate day = futureMonday(36);
        int usedBefore = usedSickMinutes(employee, day.getYear());

        create(employee, "SICK", day.atTime(9, 0), day.atTime(18, 0), "covered by nobody", serviceAccountId)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Deputy not found"));

        assertThat(usedSickMinutes(employee, day.getYear())).isEqualTo(usedBefore);
    }

    @Test
    void serviceAccountsCannotRequestLeave() throws Exception {
        LocalDate day = futureMonday(37);

        create(login("ai-agent@system.local", "password123"), "SICK", day.atTime(9, 0), day.atTime(18, 0), "a day off", 7)
                .andExpect(status().isForbidden());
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
    void anEmployeeAndTheirDeputyCannotBookTheSameDaySimultaneously() throws Exception {
        Cookie employee = login("zhou.yijun@example.com", "password123");
        Cookie deputy = login("wu.junxian@example.com", "password123");

        for (int week = 28; week < 32; week++) {
            LocalDate day = futureMonday(week);
            List<Integer> statuses = inParallel(List.of(
                    () -> create(employee, "SICK", day.atTime(9, 0), day.atTime(18, 0), "covered by deputy", 8)
                            .andReturn().getResponse().getStatus(),
                    () -> create(deputy, "PERSONAL", day.atTime(9, 0), day.atTime(18, 0), "deputy is away", 9)
                            .andReturn().getResponse().getStatus()));

            assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        }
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

    private Temporal sameOrNextWeekday(Temporal day) {
        LocalDate date = LocalDate.from(day);
        return date.getDayOfWeek().getValue() > 5 ? date.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) : date;
    }

    private int weekdays(LocalDate from, LocalDate to) {
        return (int) from.datesUntil(to.plusDays(1)).filter(day -> day.getDayOfWeek().getValue() <= 5).count();
    }

    private ResultActions calculate(Cookie cookie, LocalDateTime startTime, LocalDateTime endTime) throws Exception {
        return mockMvc.perform(post("/api/requests/calculate")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"startTime\": \"%s\", \"endTime\": \"%s\"}".formatted(startTime, endTime)));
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
