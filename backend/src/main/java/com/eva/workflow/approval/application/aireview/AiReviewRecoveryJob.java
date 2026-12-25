package com.eva.workflow.approval.application.aireview;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.AiReviewRepository;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.LostAiReviewRow;

import lombok.RequiredArgsConstructor;

/**
 * Runs the AI reviews that got lost. New ones wait in memory, so a restart drops those still queued
 * and leaves those already running PENDING; a full queue refuses them.
 *
 * <p>Safe with several instances: a request has one review row, and only the instance that inserts
 * it runs the review.
 */
@Component
@RequiredArgsConstructor
public class AiReviewRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(AiReviewRecoveryJob.class);

    /** Longer than a review can take: with the default timeouts, 2.5 minutes if every call times out. */
    private static final Duration LOST_AFTER = Duration.ofMinutes(5);

    private final AiReviewRepository aiReviewRepository;
    private final AiReviewOrchestrator orchestrator;
    private final Clock clock;

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void recoverLostReviews() {
        Instant lostBefore = clock.instant().minus(LOST_AFTER);
        for (LostAiReviewRow lost : aiReviewRepository.findLost(lostBefore)) {
            try {
                recover(lost, lostBefore);
            } catch (RuntimeException e) {
                log.error("Could not recover the AI review for requestId={}", lost.getRequestId(), e);
            }
        }
    }

    private void recover(LostAiReviewRow lost, Instant lostBefore) {
        boolean interrupted = lost.getReviewId() != null;
        if (interrupted && aiReviewRepository.deleteInterrupted(lost.getReviewId(), lostBefore) == 0) {
            return; // It finished after all, or another instance is already running it again.
        }
        log.info("Recovering the AI review for requestId={} ({})",
                lost.getRequestId(), interrupted ? "interrupted" : "never started");
        orchestrator.review(lost.getRequestId(), lost.getApplicantLocale());
    }
}
