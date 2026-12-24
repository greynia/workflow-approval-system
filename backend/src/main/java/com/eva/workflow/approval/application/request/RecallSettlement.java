package com.eva.workflow.approval.application.request;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * What a recall leaves behind: the leave already taken stays charged, the rest is refunded.
 *
 * @param returnTime    when the employee is considered back at work
 * @param takenByYear   minutes that stay charged, per calendar year
 * @param refundByYear  minutes to give back, per calendar year
 */
public record RecallSettlement(
        LocalDateTime returnTime,
        Map<Integer, Integer> takenByYear,
        Map<Integer, Integer> refundByYear
) {

    public boolean nothingTaken() {
        return takenByYear.isEmpty();
    }

    public boolean nothingToRefund() {
        return refundByYear.isEmpty();
    }

    public int refundMinutes() {
        return refundByYear.values().stream().mapToInt(Integer::intValue).sum();
    }
}
