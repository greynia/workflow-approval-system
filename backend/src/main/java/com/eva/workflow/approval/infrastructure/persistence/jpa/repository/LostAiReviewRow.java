package com.eva.workflow.approval.infrastructure.persistence.jpa.repository;

public interface LostAiReviewRow {

    Long getRequestId();

    /** Null if the review never started. */
    Long getReviewId();

    String getApplicantLocale();
}
