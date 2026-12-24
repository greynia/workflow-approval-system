package com.eva.workflow.approval.common.enums;

import java.util.List;

public enum RequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED,
    PENDING_RECALL;

    /** A leave in one of these states takes up its days: nothing else can be booked on them. */
    public static final List<RequestStatus> OCCUPYING = List.of(PENDING, APPROVED, PENDING_RECALL);
}
