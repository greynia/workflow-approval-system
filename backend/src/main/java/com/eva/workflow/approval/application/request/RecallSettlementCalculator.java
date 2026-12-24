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
 *
 * <p>What is given back is the working time still ahead, not "charged minus worked through": the
 * holiday calendar may have changed since the leave was booked, and then the two differ.
 */
@Component
@RequiredArgsConstructor
public class RecallSettlementCalculator {

    // Leave times are stored as Taipei wall-clock time.
    private static final ZoneId LEAVE_TIME_ZONE = ZoneId.of("Asia/Taipei");

    private final LeaveQuotaEngine leaveQuotaEngine;

    public RecallSettlement settle(LeaveRequestEntity leaveRequest, Instant recallRequestedAt) {
        LocalDateTime startTime = leaveRequest.getStartTime();
        LocalDateTime endTime = leaveRequest.getEndTime();
        LocalDateTime requestedAt = roundUpToHalfHour(
                LocalDateTime.ofInstant(recallRequestedAt, LEAVE_TIME_ZONE));
        Map<Integer, Integer> chargedByYear = new TreeMap<>(leaveRequest.getMinutesByYear());

        if (!requestedAt.isBefore(endTime)) {
            return new RecallSettlement(endTime, chargedByYear, Map.of());
        }
        Long employeeId = leaveRequest.getApplicant().getId();
        if (leaveQuotaEngine.workingMinutesByYear(employeeId, startTime, requestedAt).isEmpty()) {
            return new RecallSettlement(requestedAt, Map.of(), chargedByYear);
        }

        Map<Integer, Integer> takenByYear = new TreeMap<>(chargedByYear);
        Map<Integer, Integer> refundByYear = new TreeMap<>();
        leaveQuotaEngine.workingMinutesByYear(employeeId, requestedAt, endTime).forEach((year, minutesLeft) -> {
            // Leave booked before balances were split by year (V25) is charged to its first year in full.
            int chargedYear = chargedByYear.containsKey(year) ? year : startTime.getYear();
            int refund = Math.min(minutesLeft, takenByYear.getOrDefault(chargedYear, 0));
            if (refund > 0) {
                refundByYear.merge(chargedYear, refund, Integer::sum);
                takenByYear.computeIfPresent(chargedYear, (y, taken) -> taken > refund ? taken - refund : null);
            }
        });
        return new RecallSettlement(requestedAt, takenByYear, refundByYear);
    }

    private LocalDateTime roundUpToHalfHour(LocalDateTime time) {
        LocalDateTime halfHour = time.truncatedTo(ChronoUnit.HOURS).plusMinutes(time.getMinute() < 30 ? 0 : 30);
        return halfHour.isBefore(time) ? halfHour.plusMinutes(30) : halfHour;
    }
}
