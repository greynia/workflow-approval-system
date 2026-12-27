package com.eva.workflow.approval.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.eva.workflow.approval.application.admin.TaiwanCalendarApiClient;
import com.eva.workflow.approval.application.request.HolidayCalendarService;

/** A new installation gets its holidays without anyone calling the import endpoint. */
@Import({TestcontainersConfiguration.class, HolidayAutoImportIntegrationTest.CalendarConfig.class})
@SpringBootTest(properties = "app.taiwan-calendar.auto-import=true")
class HolidayAutoImportIntegrationTest {

    @Autowired
    private HolidayCalendarService holidayCalendarService;

    @TestConfiguration
    static class CalendarConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-27T04:00:00Z"), ZoneOffset.UTC);
        }

        @Bean
        @Primary
        TaiwanCalendarApiClient offlineCalendar() {
            return new TaiwanCalendarApiClient("http://localhost", 1) {
                @Override
                public List<TaiwanCalendarDay> fetchHolidaysForYear(int year) {
                    return List.of(new TaiwanCalendarDay(year + "0101", "", true, "開國紀念日"));
                }
            };
        }
    }

    @Test
    void importsTheHolidaysAtStartup() {
        // A new range each time: an answer from before the import may be cached.
        LocalDate[] end = {LocalDate.of(2027, 1, 1)};
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            end[0] = end[0].plusDays(1);
            assertThat(holidayCalendarService.getHolidayDatesBetween(LocalDate.of(2026, 1, 1), end[0]))
                    .containsExactlyInAnyOrder(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1));
        });
    }
}
