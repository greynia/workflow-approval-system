package com.eva.workflow.approval.application.request;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.stereotype.Component;

import com.eva.workflow.approval.application.exception.BadRequestApplicationException;
import com.eva.workflow.approval.common.enums.LeaveType;

import lombok.RequiredArgsConstructor;

/** The limits policy/leave-policy.zh.md sets on filing and withdrawing a leave. */
@Component
@RequiredArgsConstructor
public class LeavePolicy {

    /** Leave times are stored as Taipei wall-clock time. */
    static final ZoneId LEAVE_TIME_ZONE = ZoneId.of("Asia/Taipei");

    static final int MAX_CALENDAR_DAYS = 14;

    private static final int ANNUAL_LEAVE_MINIMUM_MINUTES = 240;
    private static final int NOTICE_WORKING_DAYS = 3;
    private static final int LONG_LEAVE_NOTICE_WORKING_DAYS = 10;
    private static final int LONG_LEAVE_MINUTES = 4 * 480;

    private final LeaveQuotaEngine leaveQuotaEngine;
    private final Clock clock;

    public LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(LEAVE_TIME_ZONE));
    }

    public void validateNewLeave(LeaveType type, LocalDateTime startTime, int durationMinutes, String reason) {
        if (type == LeaveType.ANNUAL && durationMinutes < ANNUAL_LEAVE_MINIMUM_MINUTES) {
            throw new BadRequestApplicationException("ANNUAL_LEAVE_TOO_SHORT");
        }
        if (type == LeaveType.SICK || isRequestedInAdvance(startTime.toLocalDate(), durationMinutes)) {
            return;
        }
        if (type == LeaveType.ANNUAL) {
            throw new BadRequestApplicationException("LEAVE_NOTICE_TOO_SHORT");
        }
        // An emergency may be filed late, even afterwards, but the approver has to know what happened.
        if (reason == null || reason.isBlank()) {
            throw new BadRequestApplicationException("LATE_LEAVE_REASON_REQUIRED");
        }
    }

    /**
     * A leave that has begun can no longer be cancelled by the employee alone: that would give back
     * days already taken. The approver can still reject it.
     */
    public void validateCancellable(LocalDateTime startTime) {
        if (!now().isBefore(startTime)) {
            throw new BadRequestApplicationException("Leave that has already started cannot be cancelled");
        }
    }

    private boolean isRequestedInAdvance(LocalDate startDate, int durationMinutes) {
        int noticeDays = durationMinutes >= LONG_LEAVE_MINUTES ? LONG_LEAVE_NOTICE_WORKING_DAYS : NOTICE_WORKING_DAYS;
        return !startDate.isBefore(leaveQuotaEngine.dateAfterWorkingDays(now().toLocalDate(), noticeDays));
    }
}
