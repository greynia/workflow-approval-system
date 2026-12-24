package com.eva.workflow.approval.application.policy;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.transaction.support.TransactionTemplate;

import com.eva.workflow.approval.domain.policy.service.EmbeddingPort;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.PolicyChunkRepository;

@ExtendWith(MockitoExtension.class)
class PolicyIngestionServiceTest {

    @Mock
    private PolicyChunkRepository policyChunkRepository;
    @Mock
    private EmbeddingPort embeddingPort;
    @Mock
    private TransactionTemplate transactionTemplate;

    @Test
    void startupSurvivesAnEmbeddingOutageAndKeepsTheExistingChunks() {
        when(embeddingPort.embed(any(), any())).thenThrow(new RuntimeException("503 from Gemini"));
        PolicyIngestionService service = new PolicyIngestionService(
                policyChunkRepository, embeddingPort, new PolicyProperties(true, 600, 80, 25, 5, 0.5), transactionTemplate);

        assertThatCode(() -> service.run(new DefaultApplicationArguments())).doesNotThrowAnyException();

        verifyNoInteractions(policyChunkRepository, transactionTemplate);
    }
}
