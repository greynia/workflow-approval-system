package com.eva.workflow.approval.application.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.eva.workflow.approval.common.enums.LeaveType;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.LeaveBalanceRepository;

@ExtendWith(MockitoExtension.class)
class LeaveBalanceServiceTest {

    @Mock
    private LeaveBalanceRepository leaveBalanceRepository;

    private LeaveBalanceService leaveBalanceService;

    @BeforeEach
    void setUp() {
        leaveBalanceService = new LeaveBalanceService(leaveBalanceRepository);
    }

    @Test
    void annualLeaveIsZeroWhenEmploymentIsLessThanSixMonthsByYearEnd() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 7, 2), 2026))
                .isZero();
    }

    @Test
    void annualLeaveIsThreeDaysWhenEmploymentReachesSixMonthsButNotOneYear() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 7, 1), 2026))
                .isEqualTo(3);
    }

    /** Six months fall in the year after the hire year, so that year brings 3 days as well as the 7 for one full year. */
    @Test
    void annualLeaveIncludesTheHalfYearDaysWhenTheyFallInTheNextYear() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 7, 2), 2027))
                .isEqualTo(10);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 12, 31), 2027))
                .isEqualTo(10);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 9, 1), 2028))
                .isEqualTo(10);
    }

    @Test
    void annualLeaveDoesNotGrantTheHalfYearDaysTwice() {
        // 3 days were granted in 2026 already.
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2026, 7, 1), 2027))
                .isEqualTo(7);
    }

    @Test
    void annualLeaveIsSevenDaysWhenCompletedYearsIsOne() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2025, 4, 1), 2026))
                .isEqualTo(7);
    }

    @Test
    void annualLeaveIsFourteenDaysWhenCompletedYearsIsBetweenThreeAndFour() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2023, 4, 1), 2026))
                .isEqualTo(14);
    }

    @Test
    void annualLeaveIsFifteenDaysInTheYearBeforeTenYears() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2017, 4, 1), 2026))
                .isEqualTo(15);
    }

    @Test
    void annualLeaveAddsTheFirstExtraDayAtTenCompletedYears() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2016, 4, 1), 2026))
                .isEqualTo(16);
    }

    @Test
    void annualLeaveIncreasesAfterTenYearsAndCapsAtThirtyDays() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2014, 4, 1), 2026))
                .isEqualTo(18);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2003, 4, 1), 2026))
                .isEqualTo(29);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2002, 4, 1), 2026))
                .isEqualTo(30);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(1990, 4, 1), 2026))
                .isEqualTo(30);
    }

    @Test
    void personalLeaveQuotaIsFourteenDays() {
        assertThat(leaveBalanceService.calculateQuotaMinutes(LeaveType.PERSONAL, LocalDate.of(2024, 1, 2), 2026))
                .isEqualTo(14 * 480);
    }

    @Test
    void annualLeaveHandlesLeapDayHireDate() {
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2024, 2, 29), 2024))
                .isEqualTo(3);
        assertThat(leaveBalanceService.calculateAnnualLeaveQuotaDays(LocalDate.of(2024, 2, 29), 2025))
                .isEqualTo(3);
    }
}
