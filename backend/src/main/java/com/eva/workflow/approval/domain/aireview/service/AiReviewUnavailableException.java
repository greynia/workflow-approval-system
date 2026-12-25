package com.eva.workflow.approval.domain.aireview.service;

import java.util.List;

import com.eva.workflow.approval.domain.aireview.model.AiReviewAttempt;

/** Every AI provider failed. Carries the failed attempts, so that the review can still record them. */
public class AiReviewUnavailableException extends RuntimeException {

    private final List<AiReviewAttempt> attempts;

    public AiReviewUnavailableException(List<AiReviewAttempt> attempts, Throwable cause) {
        super("No AI provider could review the request", cause);
        this.attempts = List.copyOf(attempts);
    }

    public List<AiReviewAttempt> attempts() {
        return attempts;
    }
}
