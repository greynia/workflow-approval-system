package com.eva.workflow.approval.aireview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.eva.workflow.approval.application.aireview.AiReviewOrchestrator;
import com.eva.workflow.approval.application.aireview.AiReviewRecoveryJob;
import com.eva.workflow.approval.common.enums.AiReviewErrorCode;
import com.eva.workflow.approval.common.enums.AiReviewStatus;
import com.eva.workflow.approval.common.enums.LeaveType;
import com.eva.workflow.approval.common.enums.RequestStatus;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.AiReviewEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.LeaveRequestEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.AiReviewRepository;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.EmployeeRepository;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.LeaveRequestRepository;

/** Reviews are queued in memory, so a restart loses the waiting ones and leaves the running ones PENDING. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AiReviewRecoveryIntegrationTest {

    private static final Duration LONG_AGO = Duration.ofMinutes(6);
    private static final Duration JUST_NOW = Duration.ofMinutes(1);

    /** Far in the future and a day apart, so that no other test finds these days taken. */
    private static final AtomicInteger DAY = new AtomicInteger();

    @Autowired
    private AiReviewRecoveryJob recoveryJob;

    @Autowired
    private AiReviewOrchestrator orchestrator;

    @Autowired
    private AiReviewRepository aiReviewRepository;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void runsAReviewThatNeverStarted() {
        Long requestId = leaveRequest(RequestStatus.PENDING, LONG_AGO);

        recoveryJob.recoverLostReviews();

        AiReviewEntity review = awaitCompleted(requestId);
        // The language of the original request is gone, so the applicant's own language is used.
        assertThat(review.getSummary() + review.getRiskReasonsJson()).containsPattern("\\p{IsHan}");
    }

    @ParameterizedTest
    @EnumSource(value = RequestStatus.class, names = {"PENDING", "APPROVED"})
    void runsAnInterruptedReviewAgain(RequestStatus requestStatus) {
        Long requestId = leaveRequest(requestStatus, LONG_AGO);
        pendingReview(requestId, LONG_AGO);

        recoveryJob.recoverLostReviews();

        awaitCompleted(requestId);
    }

    @Test
    void leavesReviewsAloneThatMayStillBeWaitingOrRunning() {
        Long waiting = leaveRequest(RequestStatus.PENDING, JUST_NOW);
        Long running = leaveRequest(RequestStatus.PENDING, LONG_AGO);
        Long runningReviewId = pendingReview(running, JUST_NOW);

        recoveryJob.recoverLostReviews();

        assertThat(aiReviewRepository.findByRequestId(waiting)).isEmpty();
        assertThat(aiReviewRepository.findByRequestId(running)).hasValueSatisfying(review -> {
            assertThat(review.getId()).isEqualTo(runningReviewId);
            assertThat(review.getStatus()).isEqualTo(AiReviewStatus.PENDING);
        });
    }

    @Test
    void doesNotReviewLeaveThatIsAlreadyDecided() {
        Long requestId = leaveRequest(RequestStatus.APPROVED, LONG_AGO);

        recoveryJob.recoverLostReviews();

        assertThat(aiReviewRepository.findByRequestId(requestId)).isEmpty();
    }

    @Test
    void doesNotRepeatAReviewThatFailed() {
        Long requestId = leaveRequest(RequestStatus.PENDING, LONG_AGO);
        AiReviewEntity failed = aiReviewRepository.findById(pendingReview(requestId, LONG_AGO)).orElseThrow();
        failed.markFailed(AiReviewErrorCode.SNAPSHOT_BUILD_FAILED, null);
        aiReviewRepository.save(failed);

        recoveryJob.recoverLostReviews();

        assertThat(aiReviewRepository.findByRequestId(requestId)).hasValueSatisfying(review -> {
            assertThat(review.getId()).isEqualTo(failed.getId());
            assertThat(review.getStatus()).isEqualTo(AiReviewStatus.FAILED);
        });
    }

    @Test
    void aReviewThatSomeoneElseStartedIsNotStartedTwice() {
        Long requestId = leaveRequest(RequestStatus.PENDING, JUST_NOW);
        orchestrator.review(requestId, "en");
        Long reviewId = aiReviewRepository.findByRequestId(requestId).orElseThrow().getId();

        orchestrator.review(requestId, "en");

        assertThat(aiReviewRepository.findByRequestId(requestId))
                .hasValueSatisfying(review -> assertThat(review.getId()).isEqualTo(reviewId));
    }

    /** The scheduled run may have picked the review up a moment earlier, in which case it finishes it. */
    private AiReviewEntity awaitCompleted(Long requestId) {
        return await().atMost(Duration.ofSeconds(5)).until(
                () -> aiReviewRepository.findByRequestId(requestId).orElse(null),
                review -> review != null && review.getStatus() == AiReviewStatus.COMPLETED);
    }

    private Long leaveRequest(RequestStatus status, Duration age) {
        LocalDateTime start = LocalDateTime.of(2098, 1, 1, 9, 0).plusDays(DAY.getAndIncrement());
        Long id = leaveRequestRepository.save(LeaveRequestEntity.create(
                employeeRepository.findById(6L).orElseThrow(), null, LeaveType.ANNUAL,
                start, start.plusHours(9), Map.of(2098, 480), "AI review recovery", status)).getId();
        backdate("leave_requests", id, age);
        return id;
    }

    private Long pendingReview(Long requestId, Duration age) {
        Long id = aiReviewRepository.save(AiReviewEntity.createPending(requestId)).getId();
        backdate("ai_reviews", id, age);
        return id;
    }

    private void backdate(String table, Long id, Duration age) {
        jdbcTemplate.update("UPDATE " + table + " SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minus(age)), id);
    }
}
