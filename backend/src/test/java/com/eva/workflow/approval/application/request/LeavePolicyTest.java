package com.eva.workflow.approval.application.request;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.eva.workflow.approval.common.enums.LeaveType;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.CompanyWorkScheduleEntity;

@ExtendWith(MockitoExtension.class)
class LeavePolicyTest {

    private static final int ONE_DAY = 480;

    @Mock
    private CompanyWorkScheduleService companyWorkScheduleService;
    @Mock
    private HolidayCalendarService holidayCalendarService;

    @BeforeEach
    void setUp() {
        CompanyWorkScheduleEntity schedule = mock(CompanyWorkScheduleEntity.class);
        lenient().when(schedule.getWorkDays()).thenReturn("[1,2,3,4,5]");
        lenient().when(companyWorkScheduleService.getEffectiveSchedule(any())).thenReturn(schedule);
        lenient().when(holidayCalendarService.getHolidayDatesBetween(any(), any())).thenReturn(Set.of());
    }

    // 2027-03-01 is a Monday; three working days ahead of Thursday the 4th.
    @ParameterizedTest
    @CsvSource({
            "2027-03-01T00:00:00Z, 2027-03-04,  480, true",
            "2027-03-01T00:00:00Z, 2027-03-03,  480, false",
            // Already Tuesday in Taipei, although still Monday in UTC.
            "2027-03-01T16:00:00Z, 2027-03-04,  480, false",
            // The weekend does not count: Friday, Monday and Tuesday do.
            "2027-03-05T00:00:00Z, 2027-03-10,  480, true",
            "2027-03-05T00:00:00Z, 2027-03-09,  480, false",
            // Four days or more need ten working days.
            "2027-03-01T00:00:00Z, 2027-03-15, 1920, true",
            "2027-03-01T00:00:00Z, 2027-03-12, 1920, false",
            "2027-03-01T00:00:00Z, 2027-03-12, 1890, true"
    })
    void annualLeaveNeedsNotice(Instant now, LocalDate startDate, int durationMinutes, boolean accepted) {
        var filing = assertThatCode(() -> policyAt(now)
                .validateNewLeave(LeaveType.ANNUAL, startDate.atTime(9, 0), durationMinutes, "trip"));

        if (accepted) {
            filing.doesNotThrowAnyException();
        } else {
            filing.hasMessage("LEAVE_NOTICE_TOO_SHORT");
        }
    }

    @Test
    void holidaysDoNotCountAsNotice() {
        lenient().when(holidayCalendarService.getHolidayDatesBetween(any(), any()))
                .thenReturn(Set.of(LocalDate.of(2027, 3, 2)));

        assertThatThrownBy(() -> policyAt(Instant.parse("2027-03-01T00:00:00Z"))
                .validateNewLeave(LeaveType.ANNUAL, LocalDateTime.of(2027, 3, 4, 9, 0), ONE_DAY, "trip"))
                .hasMessage("LEAVE_NOTICE_TOO_SHORT");
    }

    @ParameterizedTest
    @CsvSource({"PERSONAL", "OTHER"})
    void anEmergencyMayBeFiledLateWithAReason(LeaveType type) {
        LeavePolicy policy = policyAt(Instant.parse("2027-03-03T00:00:00Z"));
        LocalDateTime yesterday = LocalDateTime.of(2027, 3, 2, 9, 0);

        assertThatCode(() -> policy.validateNewLeave(type, yesterday, ONE_DAY, "family emergency")).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.validateNewLeave(type, yesterday, ONE_DAY, " ")).hasMessage("LATE_LEAVE_REASON_REQUIRED");
        assertThatThrownBy(() -> policy.validateNewLeave(type, yesterday, ONE_DAY, null)).hasMessage("LATE_LEAVE_REASON_REQUIRED");
        assertThatCode(() -> policy.validateNewLeave(type, yesterday.plusDays(7), ONE_DAY, null)).doesNotThrowAnyException();
    }

    @Test
    void sickLeaveNeedsNoNotice() {
        assertThatCode(() -> policyAt(Instant.parse("2027-03-03T00:00:00Z"))
                .validateNewLeave(LeaveType.SICK, LocalDateTime.of(2027, 3, 1, 9, 0), 5 * ONE_DAY, null))
                .doesNotThrowAnyException();
    }

    @Test
    void onlyAnnualLeaveHasAHalfDayMinimum() {
        LeavePolicy policy = policyAt(Instant.parse("2027-03-01T00:00:00Z"));
        LocalDateTime nextWeek = LocalDateTime.of(2027, 3, 8, 9, 0);

        assertThatThrownBy(() -> policy.validateNewLeave(LeaveType.ANNUAL, nextWeek, 210, null)).hasMessage("ANNUAL_LEAVE_TOO_SHORT");
        assertThatCode(() -> policy.validateNewLeave(LeaveType.ANNUAL, nextWeek, 240, null)).doesNotThrowAnyException();
        assertThatCode(() -> policy.validateNewLeave(LeaveType.PERSONAL, nextWeek, 30, null)).doesNotThrowAnyException();
    }

    @Test
    void leaveCanBeCancelledUntilItStartsInTaipeiTime() {
        LocalDateTime start = LocalDateTime.of(2027, 3, 4, 9, 0);

        assertThatCode(() -> policyAt(Instant.parse("2027-03-04T00:59:59Z")).validateCancellable(start)).doesNotThrowAnyException();
        assertThatThrownBy(() -> policyAt(Instant.parse("2027-03-04T01:00:00Z")).validateCancellable(start))
                .hasMessage("Leave that has already started cannot be cancelled");
    }

    private LeavePolicy policyAt(Instant now) {
        return new LeavePolicy(
                new LeaveQuotaEngine(companyWorkScheduleService, holidayCalendarService, mock(EmployeeScheduleService.class)),
                Clock.fixed(now, ZoneOffset.UTC)
        );
    }
}
