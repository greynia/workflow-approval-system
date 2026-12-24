package com.eva.workflow.approval.application.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.eva.workflow.approval.common.enums.LeaveType;
import com.eva.workflow.approval.common.enums.RequestStatus;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.LeaveRequestEntity;

@ExtendWith(MockitoExtension.class)
class RecallSettlementCalculatorTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 30, 9, 0);
    private static final LocalDateTime END = LocalDateTime.of(2027, 1, 5, 18, 0);

    @Mock
    private LeaveQuotaEngine leaveQuotaEngine;
    @Mock
    private EmployeeEntity applicant;

    private RecallSettlementCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new RecallSettlementCalculator(leaveQuotaEngine);
        when(applicant.getId()).thenReturn(7L);
    }

    @Test
    void refundsEverythingWhenTheLeaveHasNotStarted() {
        LocalDateTime dayBefore = LocalDateTime.of(2026, 12, 29, 12, 0);
        when(leaveQuotaEngine.calculateElapsedMinutesByYear(7L, START, dayBefore)).thenReturn(Map.of());

        RecallSettlement settlement = calculator.settle(crossYearLeave(), Instant.parse("2026-12-29T04:00:00Z"));

        assertThat(settlement.nothingTaken()).isTrue();
        assertThat(settlement.refundByYear()).isEqualTo(Map.of(2026, 960, 2027, 1440));
        assertThat(settlement.refundMinutes()).isEqualTo(2400);
    }

    @Test
    void refundsOnlyTheRestOfALeaveInProgressYearByYear() {
        // 02:10 UTC is 10:10 in Taipei; the half hour that has begun counts as taken.
        LocalDateTime roundedUp = LocalDateTime.of(2027, 1, 4, 10, 30);
        when(leaveQuotaEngine.calculateElapsedMinutesByYear(7L, START, roundedUp)).thenReturn(Map.of(2026, 960, 2027, 570));

        RecallSettlement settlement = calculator.settle(crossYearLeave(), Instant.parse("2027-01-04T02:10:00Z"));

        assertThat(settlement.returnTime()).isEqualTo(roundedUp);
        assertThat(settlement.takenByYear()).isEqualTo(Map.of(2026, 960, 2027, 570));
        assertThat(settlement.refundByYear()).isEqualTo(Map.of(2027, 870));
    }

    @Test
    void refundsNothingOnceTheLeaveIsOver() {
        when(leaveQuotaEngine.calculateElapsedMinutesByYear(7L, START, END)).thenReturn(Map.of(2026, 960, 2027, 1440));

        RecallSettlement settlement = calculator.settle(crossYearLeave(), Instant.parse("2027-01-08T00:00:00Z"));

        assertThat(settlement.nothingToRefund()).isTrue();
        assertThat(settlement.returnTime()).isEqualTo(END);
    }

    private LeaveRequestEntity crossYearLeave() {
        return LeaveRequestEntity.create(
                applicant, null, LeaveType.ANNUAL, START, END, Map.of(2026, 960, 2027, 1440), "trip", RequestStatus.APPROVED);
    }
}
