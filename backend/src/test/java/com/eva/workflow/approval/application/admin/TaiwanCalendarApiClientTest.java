package com.eva.workflow.approval.application.admin;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.eva.workflow.approval.application.exception.ApplicationConfigurationException;

class TaiwanCalendarApiClientTest {

    /** The import runs on the scheduler thread, so a server that never answers would block every other job. */
    @Test
    void givesUpOnAServerThatNeverAnswers() throws Exception {
        try (ServerSocket silentServer = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            TaiwanCalendarApiClient client = new TaiwanCalendarApiClient(
                    "http://localhost:" + silentServer.getLocalPort(), 1);

            assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
                    assertThatThrownBy(() -> client.fetchHolidaysForYear(2026))
                            .isInstanceOf(ApplicationConfigurationException.class)
                            .hasMessageContaining("CALENDAR_API_UNAVAILABLE"));
        }
    }
}
