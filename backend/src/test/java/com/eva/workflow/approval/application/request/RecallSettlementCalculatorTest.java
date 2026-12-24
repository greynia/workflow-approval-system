package com.eva.workflow.approval.application.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.eva.workflow.approval.common.enums.LeaveType;
import com.eva.workflow.approval.common.enums.RequestStatus;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.CompanyWorkScheduleEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.LeaveRequestEntity;

@ExtendWith(MockitoExtension.class)
class RecallSettlementCalculatorTest {

    // Monday to the Friday of the next week, across New Year: 4 working days in 2026 and 6 in 2027.
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 28, 9, 0);
    private static final LocalDateTime END = LocalDateTime.of(2027, 1, 8, 18, 0);
    private static final Map<Integer, Integer> SPLIT_BY_YEAR = Map.of(2026, 1920, 2027, 2880);

    // Wednesday in the second week, 10:00 in Taipei.
    private static final Instant SECOND_WEDNESDAY = Instant.parse("2027-01-06T02:00:00Z");
    private static final int LEFT_FROM_SECOND_WEDNESDAY = 420 + 480 + 480;

    @Mock
    private CompanyWorkScheduleService companyWorkScheduleService;
    @Mock
    private HolidayCalendarService holidayCalendarService;

    private RecallSettlementCalculator calculator;

    @BeforeEach
    void setUp() {
        CompanyWorkScheduleEntity schedule = mock(CompanyWorkScheduleEntity.class);
        lenient().when(schedule.getWorkDays()).thenReturn("[1,2,3,4,5]");
        lenient().when(schedule.getWorkStart()).thenReturn(LocalTime.of(9, 0));
        lenient().when(schedule.getWorkEnd()).thenReturn(LocalTime.of(18, 0));
        lenient().when(schedule.getLunchStart()).thenReturn(LocalTime.of(12, 0));
        lenient().when(schedule.getLunchEnd()).thenReturn(LocalTime.of(13, 0));
        lenient().when(companyWorkScheduleService.getEffectiveSchedule(any())).thenReturn(schedule);
        holidaysAre();
        calculator = new RecallSettlementCalculator(new LeaveQuotaEngine(
                companyWorkScheduleService, holidayCalendarService, mock(EmployeeScheduleService.class)));
    }

    @Test
    void refundsEverythingWhenTheLeaveHasNotStarted() {
        RecallSettlement settlement = calculator.settle(leaveCharged(SPLIT_BY_YEAR), Instant.parse("2026-12-27T04:00:00Z"));

        assertThat(settlement.nothingTaken()).isTrue();
        assertThat(settlement.refundByYear()).isEqualTo(SPLIT_BY_YEAR);
        assertThat(settlement.refundMinutes()).isEqualTo(4800);
    }

    @Test
    void refundsOnlyTheRestOfALeaveInProgressYearByYear() {
        // 02:10 UTC is 10:10 in Taipei; the half hour that has begun counts as taken.
        RecallSettlement secondWeek = calculator.settle(leaveCharged(SPLIT_BY_YEAR), Instant.parse("2027-01-06T02:10:00Z"));
        assertThat(secondWeek.returnTime()).isEqualTo(LocalDateTime.of(2027, 1, 6, 10, 30));
        assertThat(secondWeek.takenByYear()).isEqualTo(Map.of(2026, 1920, 2027, 1530));
        assertThat(secondWeek.refundByYear()).isEqualTo(Map.of(2027, 1350));

        RecallSettlement firstWeek = calculator.settle(leaveCharged(SPLIT_BY_YEAR), Instant.parse("2026-12-30T01:00:00Z"));
        assertThat(firstWeek.takenByYear()).isEqualTo(Map.of(2026, 960));
        assertThat(firstWeek.refundByYear()).isEqualTo(Map.of(2026, 960, 2027, 2880));
    }

    @Test
    void refundsNothingOnceTheLeaveIsOver() {
        RecallSettlement settlement = calculator.settle(leaveCharged(SPLIT_BY_YEAR), Instant.parse("2027-01-08T10:00:00Z"));

        assertThat(settlement.nothingToRefund()).isTrue();
        assertThat(settlement.returnTime()).isEqualTo(END);
        assertThat(settlement.takenByYear()).isEqualTo(SPLIT_BY_YEAR);
    }

    @Test
    void leaveChargedToItsStartYearInFullStillKeepsTheDaysTakenInTheNextYear() {
        // How V25 recorded the cross-year leave that already existed.
        RecallSettlement settlement = calculator.settle(leaveCharged(Map.of(2026, 4800)), SECOND_WEDNESDAY);

        assertThat(settlement.refundByYear()).isEqualTo(Map.of(2026, LEFT_FROM_SECOND_WEDNESDAY));
        assertThat(settlement.takenByYear()).isEqualTo(Map.of(2026, 4800 - LEFT_FROM_SECOND_WEDNESDAY));
    }

    @Test
    void aHolidayAddedAfterBookingDoesNotReopenALeaveThatIsOver() {
        LeaveRequestEntity leave = leaveCharged(SPLIT_BY_YEAR);
        holidaysAre(LocalDate.of(2027, 1, 1));

        assertThat(calculator.settle(leave, Instant.parse("2027-01-09T00:00:00Z")).nothingToRefund()).isTrue();
    }

    @Test
    void aHolidayRemovedAfterBookingDoesNotUseUpTheDaysStillAhead() {
        // Booked while January 1 and 4 were holidays, so those two days were never charged.
        LeaveRequestEntity leave = leaveCharged(Map.of(2026, 1920, 2027, 1920));

        RecallSettlement settlement = calculator.settle(leave, SECOND_WEDNESDAY);

        assertThat(settlement.refundByYear()).isEqualTo(Map.of(2027, LEFT_FROM_SECOND_WEDNESDAY));
    }

    private void holidaysAre(LocalDate... holidays) {
        lenient().when(holidayCalendarService.getHolidayDatesBetween(any(), any())).thenReturn(Set.of(holidays));
    }

    private LeaveRequestEntity leaveCharged(Map<Integer, Integer> minutesByYear) {
        return LeaveRequestEntity.create(
                mock(EmployeeEntity.class), null, LeaveType.ANNUAL, START, END, minutesByYear, "trip", RequestStatus.APPROVED);
    }
}
