package com.eva.workflow.approval.application.request;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Component;

import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.LeaveRequestEntity;

import lombok.RequiredArgsConstructor;

/**
 * Splits a leave request into the part already taken and the part a recall gives back.
 *
 * <p>The cut-off is when the employee asked for the recall, not when the manager got round to
 * approving it, so a slow approval does not cost the employee leave they never took.
 */
@Component
@RequiredArgsConstructor
public class RecallSettlementCalculator {

    // Leave times are stored as Taipei wall-clock time.
    private static final ZoneId LEAVE_TIME_ZONE = ZoneId.of("Asia/Taipei");

    private final LeaveQuotaEngine leaveQuotaEngine;

    public RecallSettlement settle(LeaveRequestEntity leaveRequest, Instant recallRequestedAt) {
        LocalDateTime requestedAt = roundUpToHalfHour(LocalDateTime.ofInstant(recallRequestedAt, LEAVE_TIME_ZONE));
        LocalDateTime returnTime = requestedAt.isBefore(leaveRequest.getEndTime()) ? requestedAt : leaveRequest.getEndTime();
        Map<Integer, Integer> elapsedByYear = leaveQuotaEngine.calculateElapsedMinutesByYear(
                leaveRequest.getApplicant().getId(), leaveRequest.getStartTime(), returnTime);

        Map<Integer, Integer> takenByYear = new TreeMap<>();
        Map<Integer, Integer> refundByYear = new TreeMap<>();
        leaveRequest.getMinutesByYear().forEach((year, charged) -> {
            int taken = Math.min(charged, elapsedByYear.getOrDefault(year, 0));
            if (taken > 0) {
                takenByYear.put(year, taken);
            }
            if (charged > taken) {
                refundByYear.put(year, charged - taken);
            }
        });
        return new RecallSettlement(returnTime, takenByYear, refundByYear);
    }

    private LocalDateTime roundUpToHalfHour(LocalDateTime time) {
        LocalDateTime halfHour = time.truncatedTo(ChronoUnit.HOURS).plusMinutes(time.getMinute() < 30 ? 0 : 30);
        return halfHour.isBefore(time) ? halfHour.plusMinutes(30) : halfHour;
    }
}
