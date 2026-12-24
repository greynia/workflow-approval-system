package com.eva.workflow.approval.infrastructure.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ProdLoggingTest {

    @Test
    void logsReachTheConsoleInTheProdProfile(CapturedOutput output) {
        try (var context = new SpringApplicationBuilder(Object.class)
                .web(WebApplicationType.NONE).profiles("prod").run()) {
            LoggerFactory.getLogger("prod-check").warn("visible in prod");
        }

        assertThat(output).contains("visible in prod");
    }
}
