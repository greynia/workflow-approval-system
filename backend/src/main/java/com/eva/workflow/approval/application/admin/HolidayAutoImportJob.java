package com.eva.workflow.approval.application.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.eva.workflow.approval.api.dto.admin.HolidayImportResultResponse;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.HolidayRepository;

import lombok.RequiredArgsConstructor;

/**
 * Imports the holidays of this year and the next, at startup and then every few hours until they are
 * there. Without them, leave over a public holiday is charged as working time.
 *
 * <p>Each year is imported only once, so a holiday that an admin deletes stays deleted.
 */
@Component
@ConditionalOnProperty(name = "app.taiwan-calendar.auto-import", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class HolidayAutoImportJob {

    private static final Logger log = LoggerFactory.getLogger(HolidayAutoImportJob.class);

    private static final ZoneId HOLIDAY_YEAR_ZONE = ZoneId.of("Asia/Taipei");

    private final AdminHolidayService adminHolidayService;
    private final HolidayRepository holidayRepository;
    private final Clock clock;

    @Scheduled(fixedDelay = 6, timeUnit = TimeUnit.HOURS)
    public void importMissingYears() {
        int thisYear = Year.now(clock.withZone(HOLIDAY_YEAR_ZONE)).getValue();
        importIfMissing(thisYear);
        importIfMissing(thisYear + 1);
    }

    private void importIfMissing(int year) {
        try {
            if (isImported(year)) {
                return;
            }
            HolidayImportResultResponse result = adminHolidayService.importYear(year);
            log.info("Imported the holidays of {}: {} new, {} already there",
                    year, result.imported(), result.skipped());
        } catch (RuntimeException e) {
            // Normal for next year until the government publishes its calendar.
            log.warn("Could not import the holidays of {}, will try again later: {}", year, e.getMessage());
        }
    }

    /** New Year's Day is in every calendar; other dates may be holidays that an admin added by hand. */
    private boolean isImported(int year) {
        return holidayRepository.existsByDate(LocalDate.of(year, 1, 1));
    }
}
